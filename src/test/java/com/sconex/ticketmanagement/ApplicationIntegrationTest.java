package com.sconex.ticketmanagement;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sconex.ticketmanagement.project.ProjectRepository;
import com.sconex.ticketmanagement.ticket.numbering.TicketNumberGeneratorService;
import com.sconex.ticketmanagement.ticket.workflow.AutoCloseService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end tests through the security chain. They use H2 in SQL Server mode and never read the
 * datasource from .env. Set TEST_DB_* to run against an empty, disposable SQL Server database.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:tms;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000}",
        "spring.datasource.username=${TEST_DB_USERNAME:sa}",
        "spring.datasource.password=${TEST_DB_PASSWORD:}",
        "spring.datasource.driver-class-name=${TEST_DB_DRIVER:org.h2.Driver}",
        "app.security.jwt-secret=test-secret-test-secret-test-secret-1234",
        "app.bootstrap.admin-username=superadmin",
        "app.bootstrap.admin-password=Passw0rd!",
        "app.scheduler.enabled=false",
        "app.attachments.storage-dir=target/test-attachments" })
@AutoConfigureMockMvc
@Import(ApplicationIntegrationTest.ClockConfig.class)
class ApplicationIntegrationTest {

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }

    private static final String PASSWORD = "Passw0rd!";
    private static int counter;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestClock clock;
    @Autowired AutoCloseService autoClose;
    @Autowired TicketNumberGeneratorService numbering;
    @Autowired ProjectRepository projectRepository;
    @Autowired PlatformTransactionManager transactions;

    private String admin;

    /** A project with one administrator, two developers and one business user. */
    private record Fixture(long id, String code, long adminId, long devId, long dev2Id, long businessId,
            String adminName, String devName, String dev2Name, String businessName) {
    }

    @BeforeEach
    void setUp() throws Exception {
        clock.set(TestClock.START);
        admin = login("superadmin");
    }

    @Test
    void ticketNumbersArePerProjectSharedAcrossTypesAndNeverReset() throws Exception {
        Fixture orgi = fixture("ORGI");
        Fixture abc = fixture("ABC");
        String user = login(orgi.businessName);

        assertEquals("T1-ORGI-20261208", incident(orgi, user).get("ticketNumber").asString());
        assertEquals("T2-ORGI-20261208", problem(orgi, user, null).get("ticketNumber").asString());
        assertEquals("T3-ORGI-20261208", enhancement(orgi, user).get("ticketNumber").asString());
        assertEquals("T1-ABC-20261208", enhancement(abc, login(abc.businessName)).get("ticketNumber").asString());

        clock.advance(Duration.ofDays(1));
        assertEquals("T4-ORGI-20261209", incident(orgi, login(orgi.businessName)).get("ticketNumber").asString());
    }

    @Test
    void rolledBackReservationLeavesNoGapAndNoTicket() throws Exception {
        Fixture f = fixture(null);
        var project = projectRepository.findById(f.id).orElseThrow();
        var tx = new TransactionTemplate(transactions);
        assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(s -> {
            numbering.next(project);
            throw new IllegalStateException("simulated failure");
        }));
        assertEquals("T1-" + f.code + "-20261208",
                incident(f, login(f.businessName)).get("ticketNumber").asString());
    }

    @Test
    void concurrentCreationNeverDuplicatesNumbers() throws Exception {
        Fixture f = fixture(null);
        String user = login(f.businessName);
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Callable<String>> tasks = IntStream.range(0, 24)
                    .<Callable<String>>mapToObj(i -> () -> enhancement(f, user).get("ticketNumber").asString())
                    .toList();
            Set<String> numbers = new HashSet<>();
            for (Future<String> result : pool.invokeAll(tasks)) {
                numbers.add(result.get());
            }
            Set<String> expected = new HashSet<>();
            IntStream.rangeClosed(1, 24).forEach(i -> expected.add("T" + i + "-" + f.code + "-20261208"));
            assertEquals(expected, numbers);
        }
    }

    @Test
    void projectDataIsIsolated() throws Exception {
        Fixture a = fixture(null);
        Fixture b = fixture(null);
        long ticketA = incident(a, login(a.businessName)).get("id").asLong();
        String devB = login(b.devName);
        String adminB = login(b.adminName);

        call(get("/api/projects/{p}/tickets", a.id), devB, null, 403);
        call(get("/api/projects/{p}/tickets/{t}", b.id, ticketA), devB, null, 404);
        call(get("/api/projects/{p}/dashboard", a.id), adminB, null, 403);
        call(get("/api/projects/{p}/members", a.id), adminB, null, 403);
        call(get("/api/projects/999999/tickets"), devB, null, 403);
        // A reference to another project's incident is rejected.
        call(post("/api/projects/{p}/problems", b.id), login(b.businessName), problemBody(ticketA), 400);
        // A developer of another project cannot be assigned.
        call(post("/api/projects/{p}/tickets/{t}/assign", a.id, ticketA), login(a.adminName),
                Map.of("assigneeId", b.devId), 422);
        // A stale project header is rejected.
        call(get("/api/projects/{p}/tickets", b.id).header("X-Project-Id", a.id), devB, null, 400);
        // Project administrators have no global powers.
        call(get("/api/users"), adminB, null, 403);
        call(get("/api/reports/centralized"), adminB, null, 403);
        call(get("/api/reports/centralized"), admin, null, 200);
    }

    @Test
    void projectAdminCannotAppointAdministrators() throws Exception {
        Fixture f = fixture(null);
        call(put("/api/projects/{p}/members/{u}/roles", f.id, f.devId), login(f.adminName),
                Map.of("roles", List.of("PROJECT_ADMIN")), 403);
        call(put("/api/projects/{p}/members/{u}/roles", f.id, f.devId), login(f.adminName),
                Map.of("roles", List.of("DEVELOPER", "BUSINESS_USER")), 200);
        call(put("/api/projects/{p}/members/{u}/roles", f.id, f.devId), login(f.adminName),
                Map.of("roles", List.of("SUPER_ADMIN")), 400);
    }

    @Test
    void businessUsersSeeOnlyTheirOwnTickets() throws Exception {
        Fixture f = fixture(null);
        long other = createUser("viewer" + (++counter));
        addMember(f.id, other, "BUSINESS_USER");
        long ticket = incident(f, login(f.businessName)).get("id").asLong();
        String viewer = login("viewer" + counter);

        call(get("/api/projects/{p}/tickets/{t}", f.id, ticket), viewer, null, 404);
        assertEquals(0, call(get("/api/projects/{p}/tickets", f.id), viewer, null, 200)
                .get("totalElements").asInt());
    }

    @Test
    void assignmentWorkflowReopenAndAutoClose() throws Exception {
        Fixture f = fixture(null);
        String business = login(f.businessName);
        String dev = login(f.devName);
        long id = incident(f, business).get("id").asLong();
        String base = "/api/projects/" + f.id + "/tickets/" + id;

        String projectAdmin = login(f.adminName);
        call(post(base + "/resolve"), projectAdmin, Map.of(), 409);
        call(post(base + "/assign"), dev, Map.of(), 404);
        assertEquals("ASSIGNED", call(post(base + "/assign"), projectAdmin, Map.of("assigneeId", f.devId), 200)
                .get("status").asString());
        call(post(base + "/assign"), dev, Map.of("assigneeId", f.dev2Id), 409);
        call(post(base + "/reassign"), dev, Map.of("assigneeId", f.dev2Id, "comments", "handover"), 200);
        call(post(base + "/assign"), business, Map.of(), 403);
        dev = login(f.dev2Name);
        call(patch(base + "/status"), dev, Map.of("status", "CLOSED"), 409);
        call(patch(base + "/status"), dev, Map.of("status", "IN_PROGRESS"), 200);

        JsonNode resolved = call(post(base + "/resolve"), dev, Map.of("comments", "fixed"), 200);
        Instant deadline = Instant.parse(resolved.get("autoCloseDate").asString());
        assertEquals(Instant.parse(resolved.get("resolvedDate").asString()).plus(Duration.ofHours(24)), deadline);

        // One millisecond before the deadline: not closed, and the creator may reopen.
        clock.set(deadline.minusMillis(1));
        assertEquals(0, autoClose.closeDueTickets());
        business = login(f.businessName);
        JsonNode reopened = call(post(base + "/reopen"), business, Map.of("reason", "still broken"), 200);
        assertEquals("IN_PROGRESS", reopened.get("status").asString());
        assertTrue(reopened.get("autoCloseDate").isNull());

        // Exactly at the deadline: reopening is refused and the scheduler closes it once.
        dev = login(f.dev2Name);
        deadline = Instant.parse(call(post(base + "/resolve"), dev, Map.of(), 200).get("autoCloseDate").asString());
        clock.set(deadline);
        business = login(f.businessName);
        call(post(base + "/reopen"), business, Map.of("reason", "late"), 409);
        assertEquals(1, autoClose.closeDueTickets());
        assertEquals(0, autoClose.closeDueTickets());
        assertEquals("CLOSED", call(get(base), business, null, 200).get("status").asString());
        call(post(base + "/reopen"), business, Map.of("reason", "late"), 409);

        List<String> actions = new ArrayList<>();
        call(get(base + "/history"), business, null, 200)
                .forEach(h -> actions.add(h.get("actionType").asString()));
        assertTrue(actions.containsAll(
                List.of("CREATED", "ASSIGNED", "REASSIGNED", "RESOLVED", "REOPENED", "AUTO_CLOSED")));
        assertEquals(2, call(get(base + "/assignments"), business, null, 200).size());
        assertTrue(call(get("/api/notifications/unread"), business, null, 200).get("totalElements").asInt() > 0);
        call(patch("/api/notifications/read-all"), business, null, 200);
        assertEquals(0, call(get("/api/notifications/unread"), business, null, 200).get("totalElements").asInt());
    }

    @Test
    void worklogsAreCalculatedByTheServerAndSummed() throws Exception {
        Fixture f = fixture(null);
        long id = incident(f, login(f.businessName)).get("id").asLong();
        String dev = login(f.devName);
        String url = "/api/projects/" + f.id + "/tickets/" + id + "/worklogs";
        call(post("/api/projects/{p}/tickets/{t}/assign", f.id, id), login(f.adminName),
                Map.of("assigneeId", f.devId), 200);

        long first = call(post(url), dev, worklog("09:00", "10:30"), 201).get("id").asLong();
        call(post(url), dev, worklog("11:00", "12:00"), 201);
        call(post(url), dev, worklog("23:00", "01:00"), 422);
        call(post(url), login(f.adminName), worklog("09:00", "10:00"), 403);
        // The ticket is hidden from the other developer, and so are its worklogs.
        call(put("/api/projects/{p}/worklogs/{w}", f.id, first), login(f.dev2Name), worklog("09:00", "10:00"), 404);
        call(put("/api/projects/{p}/worklogs/{w}", f.id, first), dev, worklog("09:00", "11:00"), 200);

        assertEquals(3.0, call(get(url), dev, null, 200).get("totalHours").asDouble());
        assertEquals(3.0, call(get("/api/projects/{p}/tickets/{t}", f.id, id), dev, null, 200)
                .get("totalHours").asDouble());
        assertEquals(3.0, call(get("/api/projects/{p}/developers/{d}/worklogs", f.id, f.devId), dev, null, 200)
                .get("totalHours").asDouble());

        JsonNode dashboard = call(get("/api/projects/{p}/dashboard?priority=P1", f.id), dev, null, 200);
        assertEquals(1, dashboard.get("total").asInt());
        assertEquals(0, dashboard.get("unassigned").asInt());
        assertEquals(3.0, dashboard.get("totalWorklogHours").asDouble());
        assertEquals(1, dashboard.get("createdOverTime").size());
    }

    @Test
    void attachmentsAreValidatedAndAuthorised() throws Exception {
        Fixture f = fixture(null);
        Fixture other = fixture(null);
        String user = login(f.businessName);
        long id = incident(f, user).get("id").asLong();
        String url = "/api/projects/" + f.id + "/tickets/" + id + "/attachments";

        var good = new MockMultipartFile("file", "../../notes.txt", "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8));
        JsonNode saved = call(multipart(url).file(good), user, null, 201);
        assertEquals("notes.txt", saved.get("fileName").asString());
        assertFalse(saved.has("storageKey"));

        call(multipart(url).file(new MockMultipartFile("file", "run.exe", "text/plain", new byte[] { 1 })),
                user, null, 422);
        call(multipart(url).file(new MockMultipartFile("file", "fake.png", "image/png", "text".getBytes())),
                user, null, 422);

        long attachment = saved.get("id").asLong();
        mvc.perform(get("/api/projects/{p}/attachments/{a}/download", f.id, attachment)
                .header("Authorization", "Bearer " + user))
                .andExpect(r -> assertEquals("hello", r.getResponse().getContentAsString()));
        String outsider = login(other.devName);
        call(get("/api/projects/{p}/attachments/{a}/download", f.id, attachment), outsider, null, 403);
        call(get("/api/projects/{p}/attachments/{a}/download", other.id, attachment), outsider, null, 404);
        call(delete("/api/projects/{p}/attachments/{a}", f.id, attachment), user, null, 204);
    }

    @Test
    void exportsReportsAndRecordsAuditTrail() throws Exception {
        Fixture f = fixture(null);
        incident(f, login(f.businessName));
        String projectAdmin = login(f.adminName);
        for (String format : List.of("csv", "xlsx")) {
            for (String report : List.of("tickets", "worklogs", "developer-workload")) {
                mvc.perform(get("/api/projects/{p}/reports/" + report + "?format=" + format, f.id)
                        .header("Authorization", "Bearer " + projectAdmin))
                        .andExpect(r -> assertEquals(200, r.getResponse().getStatus()));
            }
        }
        call(get("/api/projects/{p}/reports/tickets", f.id), login(f.devName), null, 403);
        assertTrue(call(get("/api/audit-logs"), admin, null, 200).get("totalElements").asInt() > 0);
        call(get("/api/audit-logs"), projectAdmin, null, 403);
    }

    @Test
    void tokensRotateAndLogoutAndDeactivationTakeEffect() throws Exception {
        long id = createUser("tokenuser");
        JsonNode first = call(post("/api/auth/login"), null,
                Map.of("username", "tokenuser@example.com", "password", PASSWORD), 200);
        Map<String, String> oldRefresh = Map.of("refreshToken", first.get("refreshToken").asString());
        JsonNode second = call(post("/api/auth/refresh"), null, oldRefresh, 200);
        call(get("/api/auth/me"), second.get("accessToken").asString(), null, 200);
        // Replaying the rotated token ends the whole session.
        call(post("/api/auth/refresh"), null, oldRefresh, 401);
        call(get("/api/auth/me"), second.get("accessToken").asString(), null, 401);

        JsonNode session = call(post("/api/auth/login"), null,
                Map.of("username", "tokenuser@example.com", "password", PASSWORD), 200);
        String access = session.get("accessToken").asString();
        call(post("/api/auth/logout"), access,
                Map.of("refreshToken", session.get("refreshToken").asString()), 204);
        call(get("/api/auth/me"), access, null, 401);

        String again = login("tokenuser");
        call(patch("/api/users/{u}/status", id), admin, Map.of("active", false), 200);
        call(get("/api/auth/me"), again, null, 401);
        call(post("/api/auth/login"), null, Map.of("username", "tokenuser@example.com", "password", PASSWORD), 401);
        call(get("/api/auth/me"), "not-a-token", null, 401);
    }

    @Test
    void apiDocumentationIsGenerated() throws Exception {
        JsonNode docs = call(get("/v3/api-docs"), null, null, 200);
        assertTrue(docs.get("paths").has("/api/projects/{projectId}/tickets/{ticketId}/reopen"));
    }

    @Test
    void projectAndUserRulesAreEnforced() throws Exception {
        Fixture f = fixture(null);
        // Duplicate project code and duplicate email are rejected.
        call(post("/api/projects"), admin, Map.of("name", "Other " + f.code, "code", f.code,
                "timeZone", "UTC"), 409);
        call(post("/api/users"), admin, Map.of("email", f.devName + "@example.com",
                "fullName", "x", "password", PASSWORD), 409);
        // The code cannot be changed, even when a client sends one.
        JsonNode updated = call(put("/api/projects/{p}", f.id), login(f.adminName),
                Map.of("name", "Renamed " + f.code, "code", "HACKED", "timeZone", "UTC",
                        "allowOvernightWorklogs", false), 200);
        assertEquals(f.code, updated.get("code").asString());
        // A deactivated project is closed to its members.
        String dev = login(f.devName);
        call(patch("/api/projects/{p}/status", f.id), admin, Map.of("status", "INACTIVE"), 200);
        call(get("/api/projects/{p}/tickets", f.id), dev, null, 403);
        call(patch("/api/projects/{p}/status", f.id), admin, Map.of("status", "ACTIVE"), 200);
        // A removed member loses access at once.
        call(delete("/api/projects/{p}/members/{u}", f.id, f.devId), admin, null, 204);
        call(get("/api/projects/{p}/tickets", f.id), dev, null, 403);
    }

    @Test
    void deleteUserOnlyWhenNoHistoryExists() throws Exception {
        long free = createUser("free" + (++counter));
        call(delete("/api/users/{u}", 0), admin, null, 400);
        call(delete("/api/users/abc"), admin, null, 400);
        call(delete("/api/users/{u}", 999999), admin, null, 404);
        call(delete("/api/users/{u}", free), null, null, 401);
        Fixture f = fixture(null);
        call(delete("/api/users/{u}", free), login(f.businessName), null, 403);
        // Own account, and a user with project membership/tickets, are protected.
        long adminId = call(get("/api/auth/me"), admin, null, 200).get("id").asLong();
        call(delete("/api/users/{u}", adminId), admin, null, 400);
        incident(f, login(f.businessName));
        call(delete("/api/users/{u}", f.businessId), admin, null, 409);
        call(get("/api/users/{u}", f.businessId), admin, null, 200);
        call(delete("/api/users/{u}", free), admin, null, 204);
        call(get("/api/users/{u}", free), admin, null, 404);
    }

    @Test
    void deleteRoleProtectsSystemAndAssignedRoles() throws Exception {
        long custom = call(post("/api/roles"), admin, Map.of("code", "CUSTOM" + (++counter), "name", "Custom",
                "scope", "PROJECT"), 201).get("id").asLong();
        long system = 0;
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            if ("DEVELOPER".equals(r.get("code").asString())) {
                system = r.get("id").asLong();
            }
        }
        Fixture f = fixture(null);
        call(delete("/api/roles/{r}", system), admin, null, 409);
        call(delete("/api/roles/{r}", 999999), admin, null, 404);
        call(delete("/api/roles/{r}", custom), login(f.devName), null, 403);
        call(delete("/api/roles/{r}", custom), admin, null, 204);
        call(delete("/api/roles/{r}", custom), admin, null, 404);
    }

    @Test
    void deleteProjectOnlyWhenEmpty() throws Exception {
        long empty = call(post("/api/projects"), admin, Map.of("name", "Empty" + (++counter), "code", "E" + counter,
                "timeZone", "UTC"), 201).get("id").asLong();
        Fixture f = fixture(null);
        call(delete("/api/projects/{p}", f.id), admin, null, 409);
        call(delete("/api/projects/{p}", empty), login(f.adminName), null, 403);
        call(delete("/api/projects/{p}", 999999), admin, null, 404);
        call(delete("/api/projects/{p}", -1), admin, null, 400);
        call(delete("/api/projects/{p}", empty), admin, null, 204);
        call(get("/api/projects/{p}", empty), admin, null, 404);
        call(get("/api/projects/{p}", f.id), admin, null, 200);
    }

    @Test
    void deleteTicketIsSoftAndBlockedByLiveDependents() throws Exception {
        Fixture f = fixture(null);
        String biz = login(f.businessName);
        String pa = login(f.adminName);
        long inc = incident(f, biz).get("id").asLong();
        long prob = problem(f, biz, inc).get("id").asLong();
        long enh = enhancement(f, biz).get("id").asLong();
        call(delete("/api/projects/{p}/tickets/{t}", f.id, enh), biz, null, 403);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, 999999), pa, null, 404);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, 0), pa, null, 400);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, enh), null, null, 401);
        // A live problem links to the incident, so it cannot go first.
        call(delete("/api/projects/{p}/tickets/{t}", f.id, inc), pa, null, 409);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, prob), pa, null, 204);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, inc), pa, null, 204);
        call(get("/api/projects/{p}/tickets/{t}", f.id, inc), pa, null, 404);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, inc), pa, null, 404);
        // Soft delete: the row and its history remain, and the project can no longer be deleted.
        call(delete("/api/projects/{p}", f.id), admin, null, 409);
        // Other tickets stay visible and numbering continues.
        call(get("/api/projects/{p}/tickets/{t}", f.id, enh), pa, null, 200);
        // Live worklog blocks deletion.
        String dev = login(f.devName);
        call(post("/api/projects/{p}/tickets/{t}/assign", f.id, enh), pa, Map.of("assigneeId", f.devId), 200);
        call(post("/api/projects/{p}/tickets/{t}/worklogs", f.id, enh), dev, worklog("09:00", "11:00"), 201);
        call(delete("/api/projects/{p}/tickets/{t}", f.id, enh), pa, null, 409);
    }

    @Test
    void ticketEditIsAllowedForBusinessUsersAndDeniedForDevelopers() throws Exception {
        Fixture f = fixture(null);
        Fixture other = fixture(null);
        String biz = login(f.businessName);
        String dev = login(f.devName);
        String pa = login(f.adminName);
        // BUSINESS_USER can create tickets and edit them in their own project, also after work has started.
        long id = incident(f, biz).get("id").asLong();
        Map<String, Object> edit = Map.of("summary", "Edited", "description", "Edited text");
        assertEquals("Edited", call(put("/api/projects/{p}/tickets/{t}", f.id, id), biz, edit, 200)
                .get("summary").asString());
        call(post("/api/projects/{p}/tickets/{t}/assign", f.id, id), pa, Map.of("assigneeId", f.devId), 200);
        call(patch("/api/projects/{p}/tickets/{t}/status", f.id, id), dev, Map.of("status", "IN_PROGRESS"), 200);
        call(put("/api/projects/{p}/tickets/{t}", f.id, id), biz, edit, 200);
        // DEVELOPER can view and work the ticket but not edit it.
        call(get("/api/projects/{p}/tickets/{t}", f.id, id), dev, null, 200);
        call(put("/api/projects/{p}/tickets/{t}", f.id, id), dev, edit, 403);
        // A business user of another project cannot reach this project's tickets.
        call(put("/api/projects/{p}/tickets/{t}", f.id, id), login(other.businessName), edit, 403);
        // Project administrators only view tickets: they cannot edit, not even one that is still NEW.
        call(put("/api/projects/{p}/tickets/{t}", f.id, id), pa, edit, 403);
        call(put("/api/projects/{p}/tickets/{t}", f.id, id), admin, edit, 403);
        call(get("/api/projects/{p}/tickets/{t}", f.id, id), pa, null, 200);
        call(get("/api/projects/{p}/tickets", f.id), pa, null, 200);
        call(post("/api/projects/{p}/incidents", f.id), pa, Map.of("incidentDate", "2026-01-05", "summary", "x",
                "description", "y", "usersImpacted", 1, "priority", "P2"), 403);
        call(post("/api/projects/{p}/problems", f.id), pa, Map.of("problemDate", "2026-01-05", "summary", "x",
                "description", "y", "usersImpacted", 1, "incidentTicketId", id), 403);
        call(post("/api/projects/{p}/enhancements", f.id), pa, Map.of("enhancementDate", "2026-01-05",
                "summary", "x", "description", "y"), 403);
        // Role-permission mapping: only the two intended changes.
        Map<String, List<String>> perms = new HashMap<>();
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            List<String> p = new ArrayList<>();
            r.get("permissions").forEach(n -> p.add(n.asString()));
            perms.put(r.get("code").asString(), p);
        }
        assertTrue(perms.get("BUSINESS_USER").contains("TICKET_UPDATE"));
        assertTrue(perms.get("BUSINESS_USER").containsAll(List.of("TICKET_CREATE_INCIDENT", "TICKET_CREATE_PROBLEM",
                "TICKET_CREATE_ENHANCEMENT", "TICKET_VIEW_OWN", "PROJECT_VIEW", "TICKET_REOPEN_OWN")));
        assertFalse(perms.get("DEVELOPER").contains("TICKET_UPDATE"));
        assertFalse(perms.get("DEVELOPER").contains("TICKET_VIEW_ALL"));
        assertTrue(perms.get("DEVELOPER").containsAll(List.of("TICKET_VIEW_GROUP", "TICKET_ASSIGN_SELF",
                "TICKET_ASSIGN_OTHERS", "TICKET_BE_ASSIGNED", "TICKET_STATUS_UPDATE", "TICKET_RESOLVE",
                "WORKLOG_CREATE", "WORKLOG_VIEW", "ATTACHMENT_UPLOAD", "DASHBOARD_VIEW")));
        for (String adminRole : List.of("SUPER_ADMIN", "PROJECT_ADMIN")) {
            for (String code : List.of("TICKET_CREATE_INCIDENT", "TICKET_CREATE_PROBLEM",
                    "TICKET_CREATE_ENHANCEMENT", "TICKET_UPDATE")) {
                assertFalse(perms.get(adminRole).contains(code), adminRole + " must not hold " + code);
            }
            assertTrue(perms.get(adminRole).containsAll(List.of("TICKET_VIEW_ALL", "TICKET_ASSIGN_OTHERS",
                    "TICKET_STATUS_UPDATE", "TICKET_RESOLVE", "TICKET_DELETE")));
        }
        assertTrue(perms.get("BUSINESS_USER").contains("TICKET_UPDATE"));
        // The matrix refuses to give them back.
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            if ("PROJECT_ADMIN".equals(r.get("code").asString())) {
                List<String> withUpdate = new ArrayList<>(perms.get("PROJECT_ADMIN"));
                withUpdate.add("TICKET_UPDATE");
                call(put("/api/roles/{r}/permissions", r.get("id").asLong()), admin,
                        Map.of("permissionCodes", withUpdate), 400);
            }
        }
    }

    @Test
    void passwordResetCannotTakeOverAMorePrivilegedAccount() throws Exception {
        int n = ++counter;
        String code = "USER_ADMIN_" + n;
        long role = call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", "GLOBAL"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes", List.of("USER_MANAGE")), 200);
        long managerId = createUser("usermanager" + n);
        long plainId = createUser("plain" + n);
        call(put("/api/users/{u}/global-roles", managerId), admin, Map.of("roles", List.of(code)), 200);
        String manager = login("usermanager" + n);
        long superId = call(get("/api/auth/me"), admin, null, 200).get("id").asLong();
        Map<String, String> takeover = Map.of("email", "superadmin@example.com", "fullName", "Super Administrator",
                "newPassword", "Taken0ver!");

        call(put("/api/users/{u}", superId), manager, takeover, 403);
        login("superadmin");

        // Users without extra global rights, and the manager's own account, can still be reset.
        call(put("/api/users/{u}", plainId), manager, Map.of("email", "plain" + n + "@example.com",
                "fullName", "plain", "newPassword", PASSWORD), 200);
        call(put("/api/users/{u}", managerId), manager, Map.of("email", "usermanager" + n + "@example.com",
                "fullName", "manager", "newPassword", PASSWORD), 200);
        // A super administrator can reset anybody, and the manager can still edit a profile without a password.
        call(put("/api/users/{u}", managerId), admin, Map.of("email", "usermanager" + n + "@example.com",
                "fullName", "manager", "newPassword", PASSWORD), 200);
        call(put("/api/users/{u}", superId), login("usermanager" + n),
                Map.of("email", "superadmin@example.com", "fullName", "Super Administrator"), 200);
    }

    // ---- helpers ----

    private Fixture fixture(String requestedCode) throws Exception {
        int n = ++counter;
        String code = requestedCode != null ? requestedCode : "PRJ" + n;
        long projectId = call(post("/api/projects"), admin, Map.of("name", "Project " + code, "code", code,
                "timeZone", "Asia/Kolkata", "allowOvernightWorklogs", false), 201).get("id").asLong();
        long adminId = createUser("pa" + n);
        long devId = createUser("dev" + n);
        long dev2Id = createUser("devb" + n);
        long businessId = createUser("biz" + n);
        addMember(projectId, adminId, "PROJECT_ADMIN");
        addMember(projectId, devId, "DEVELOPER");
        addMember(projectId, dev2Id, "DEVELOPER");
        addMember(projectId, businessId, "BUSINESS_USER");
        return new Fixture(projectId, code, adminId, devId, dev2Id, businessId, "pa" + n, "dev" + n, "devb" + n,
                "biz" + n);
    }

    private long createUser(String name) throws Exception {
        return call(post("/api/users"), admin, Map.of("email", name + "@example.com",
                "fullName", name, "password", PASSWORD), 201).get("id").asLong();
    }

    private void addMember(long projectId, long userId, String role) throws Exception {
        call(post("/api/projects/{p}/members", projectId), admin,
                Map.of("userId", userId, "roles", List.of(role)), 201);
    }

    /** Users created through the API sign in with their email; the bootstrap admin keeps its username. */
    private static String loginName(String name) {
        return name.equals("superadmin") || name.contains("@") ? name : name + "@example.com";
    }

    private String login(String username) throws Exception {
        return call(post("/api/auth/login"), null, Map.of("username", loginName(username), "password", PASSWORD), 200)
                .get("accessToken").asString();
    }

    private JsonNode incident(Fixture f, String token) throws Exception {
        return call(post("/api/projects/{p}/incidents", f.id), token, Map.of("incidentDate", "2026-12-08",
                "summary", "Outage", "description", "Service down", "usersImpacted", 10, "priority", "P1"), 201);
    }

    private static Map<String, Object> problemBody(Long incidentId) {
        Map<String, Object> body = new HashMap<>(Map.of("problemDate", "2026-12-08", "summary", "Root cause",
                "description", "Recurring", "usersImpacted", 3));
        body.put("incidentTicketId", incidentId);
        return body;
    }

    private JsonNode problem(Fixture f, String token, Long incidentId) throws Exception {
        return call(post("/api/projects/{p}/problems", f.id), token, problemBody(incidentId), 201);
    }

    private JsonNode enhancement(Fixture f, String token) throws Exception {
        return call(post("/api/projects/{p}/enhancements", f.id), token, Map.of("enhancementDate", "2026-12-08",
                "summary", "Dark mode", "description", "Please add"), 201);
    }

    private static Map<String, String> worklog(String start, String end) {
        return Map.of("workDate", "2026-12-08", "startTime", start, "endTime", end, "description", "analysis");
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String token, Object body, int expected)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return send(request, token, expected);
    }

    private JsonNode call(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request,
            String token, Object body, int expected) throws Exception {
        return send(request, token, expected);
    }

    private JsonNode send(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request,
            String token, int expected) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mvc.perform(request).andReturn();
        String text = result.getResponse().getContentAsString();
        assertEquals(expected, result.getResponse().getStatus(),
                () -> result.getRequest().getMethod() + " " + result.getRequest().getRequestURI() + " -> " + text);
        return text.isBlank() ? json.nullNode() : json.readTree(text);
    }
}
