package com.sconex.ticketmanagement;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.sconex.ticketmanagement.notification.Notification;
import com.sconex.ticketmanagement.notification.NotificationRepository;
import com.sconex.ticketmanagement.notification.NotificationType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** TICKET_VIEW_GROUP: two application groups, two developers, each supporting one of them. */
@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:tms_visibility;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000}",
        "spring.datasource.username=${TEST_DB_USERNAME:sa}",
        "spring.datasource.password=${TEST_DB_PASSWORD:}",
        "spring.datasource.driver-class-name=${TEST_DB_DRIVER:org.h2.Driver}",
        "app.security.jwt-secret=test-secret-test-secret-test-secret-1234",
        "app.bootstrap.admin-username=superadmin",
        "app.bootstrap.admin-password=Passw0rd!",
        "app.scheduler.enabled=false",
        "app.attachments.storage-dir=target/test-attachments-visibility" })
@AutoConfigureMockMvc
class SupportGroupVisibilityIntegrationTest {

    private static final String PASSWORD = "Passw0rd!";
    private static int counter;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired NotificationRepository notifications;

    private String admin;
    /** Staff token whose custom role can create tickets: admins are view-only and cannot. */
    private String raiser;

    /** mobileDev supports only the Mobile App group, webDev only the Web Application group. */
    private record World(long p, long customer, long web, long mobile, long mobileMember, String pa, String mobileDev,
            String webDev, String business, long mobileDevId, long webDevId, long businessId, long webTicket,
            long mobileTicket, long plainTicket, long businessTicket) {
    }

    @Test
    void migrationMovesDevelopersToGroupVisibility() throws Exception {
        admin = login("superadmin");
        Map<String, List<String>> perms = new HashMap<>();
        long developerRole = 0;
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            List<String> codes = new ArrayList<>();
            r.get("permissions").forEach(n -> codes.add(n.asString()));
            perms.put(r.get("code").asString(), codes);
            if (r.get("code").asString().equals("DEVELOPER")) {
                developerRole = r.get("id").asLong();
            }
        }
        assertTrue(perms.get("DEVELOPER").contains("TICKET_VIEW_GROUP"));
        assertFalse(perms.get("DEVELOPER").contains("TICKET_VIEW_ALL"));
        assertTrue(perms.get("SUPER_ADMIN").contains("TICKET_VIEW_ALL"));
        assertTrue(perms.get("PROJECT_ADMIN").contains("TICKET_VIEW_ALL"));

        JsonNode matrix = call(get("/api/permissions/matrix?roleId={r}", developerRole), admin, null, 200);
        JsonNode found = null;
        for (JsonNode module : matrix.get("modules")) {
            for (JsonNode permission : module.get("advancedPermissions")) {
                if (permission.get("permissionCode").asString().equals("TICKET_VIEW_GROUP")) {
                    assertEquals("TICKETS", module.get("moduleCode").asString());
                    assertEquals("Ticket Management", module.get("moduleGroup").asString());
                    found = permission;
                }
            }
        }
        assertNotNull(found, "TICKET_VIEW_GROUP is missing from the matrix");
        assertEquals("View tickets of my support groups", found.get("permissionName").asString());
    }

    @Test
    void listSearchFiltersAndDetailFollowTheSupportGroup() throws Exception {
        World w = world();
        assertEquals(Set.of(w.mobileTicket), ids(w, w.mobileDev, "/tickets"));
        assertEquals(Set.of(w.webTicket), ids(w, w.webDev, "/tickets"));
        assertEquals(Set.of(w.webTicket, w.mobileTicket, w.plainTicket, w.businessTicket), ids(w, w.pa, "/tickets"));
        assertEquals(Set.of(w.businessTicket), ids(w, w.business, "/tickets"));
        assertEquals(Set.of(w.mobileTicket), ids(w, w.mobileDev, "/incidents"));
        assertEquals(Set.of(w.mobileTicket), ids(w, w.mobileDev, "/tickets?unassigned=true"));
        assertEquals(Set.of(), ids(w, w.mobileDev, "/tickets?q=web"));
        assertEquals(Set.of(), ids(w, w.mobileDev, "/tickets?developerId=" + w.webDevId));

        // Totals and pages come from the restricted query.
        JsonNode page = call(get("/api/projects/{p}/tickets?size=1&page=1", w.p), w.mobileDev, null, 200);
        assertEquals(1, page.get("totalElements").asInt());
        assertEquals(1, page.get("totalPages").asInt());
        assertEquals(0, page.get("content").size());

        call(get("/api/projects/{p}/tickets/{t}", w.p, w.mobileTicket), w.mobileDev, null, 200);
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.webTicket), w.webDev, null, 200);
        for (long hidden : List.of(w.webTicket, w.plainTicket, w.businessTicket)) {
            call(get("/api/projects/{p}/tickets/{t}", w.p, hidden), w.mobileDev, null, 404);
        }
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.mobileTicket), w.webDev, null, 404);
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.webTicket), w.business, null, 404);
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.webTicket), w.pa, null, 200);
    }

    @Test
    void everyTicketEndpointAnswers404ForAHiddenTicket() throws Exception {
        World w = world();
        long attachment = upload(w, w.webDev, w.webTicket);
        long worklog = logWork(w, w.webDev, w.webTicket, "09:00", "11:00");
        Object[] at = { w.p, w.webTicket };
        String dev = w.mobileDev;
        String base = "/api/projects/{p}/tickets/{t}";

        for (String path : List.of("", "/history", "/assignments", "/support-team", "/attachments", "/worklogs")) {
            call(get(base + path, at), dev, null, 404);
        }
        call(put(base, at), dev, Map.of("summary", "x", "description", "y"), 404);
        call(post(base + "/assign", at), dev, Map.of(), 404);
        call(post(base + "/reassign", at), dev, Map.of("assigneeId", w.mobileDevId), 404);
        call(patch(base + "/status", at), dev, Map.of("status", "IN_PROGRESS"), 404);
        call(post(base + "/resolve", at), dev, Map.of(), 404);
        call(post(base + "/reopen", at), dev, Map.of("reason", "again"), 404);
        call(post(base + "/worklogs", at), dev, worklogBody("12:00", "13:00"), 404);
        send(multipart(base + "/attachments", at).file(textFile()), dev, 404);
        send(get("/api/projects/{p}/attachments/{a}/download", w.p, attachment), dev, 404);
        call(delete("/api/projects/{p}/attachments/{a}", w.p, attachment), dev, null, 404);
        call(put("/api/projects/{p}/worklogs/{w}", w.p, worklog), dev, worklogBody("09:00", "10:00"), 404);
        call(delete("/api/projects/{p}/worklogs/{w}", w.p, worklog), dev, null, 404);

        // Deleting needs TICKET_DELETE, which only a custom role gives a developer; the rule still applies.
        grantExtraRole(w, w.mobileDevId, "TICKET_DELETE");
        call(delete(base, at), dev, null, 404);
        call(delete(base, w.p, w.mobileTicket), dev, null, 204);
    }

    @Test
    void assignmentFromAnotherGroupGivesAccessAndReassignmentTakesItAway() throws Exception {
        World w = world();
        assign(w, w.webTicket, w.mobileDevId, "assign");
        assertEquals(Set.of(w.mobileTicket, w.webTicket), ids(w, w.mobileDev, "/tickets"));
        assertEquals(Set.of(w.webTicket), ids(w, w.webDev, "/tickets"));
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.webTicket), w.mobileDev, null, 200);
        assertEquals(2, dashboard(w, w.mobileDev).get("total").asInt());
        long theirs = logWork(w, w.webDev, w.webTicket, "13:00", "14:00");
        call(put("/api/projects/{p}/worklogs/{w}", w.p, theirs), w.mobileDev, worklogBody("13:00", "15:00"), 403);
        long worklog = logWork(w, w.mobileDev, w.webTicket, "09:00", "10:00");

        // The previous assignee can no longer open the ticket, so is not told about the reassignment.
        assign(w, w.webTicket, w.webDevId, "reassign");
        assertEquals(Set.of(w.mobileTicket), ids(w, w.mobileDev, "/tickets"));
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.webTicket), w.mobileDev, null, 404);
        assertFalse(sent(w.mobileDevId, w.webTicket).contains(NotificationType.TICKET_REASSIGNED));
        assertFalse(notifiedTickets(w.mobileDev).contains(w.webTicket));

        // Work logged while assigned disappears together with the ticket.
        call(put("/api/projects/{p}/worklogs/{w}", w.p, worklog), w.mobileDev, worklogBody("09:00", "11:00"), 404);
        JsonNode own = call(get("/api/projects/{p}/developers/{d}/worklogs", w.p, w.mobileDevId), w.mobileDev, null,
                200);
        assertEquals(0, own.get("worklogs").get("totalElements").asInt());
        assertEquals(0.0, own.get("totalHours").asDouble());
    }

    @Test
    void membershipAndTicketOwnershipDecideVisibility() throws Exception {
        World w = world();
        // Without a group, only the creator and the assignee see a ticket.
        grantExtraRole(w, w.mobileDevId, "TICKET_CREATE_INCIDENT");
        long ownPlain = ticket(w, w.mobileDev, null, "Own note", null);
        assertEquals(Set.of(w.mobileTicket, ownPlain), ids(w, w.mobileDev, "/tickets"));
        assertFalse(ids(w, w.webDev, "/tickets").contains(ownPlain));
        assign(w, w.plainTicket, w.webDevId, "assign");
        assertEquals(Set.of(w.webTicket, w.plainTicket), ids(w, w.webDev, "/tickets"));

        // An inactive membership gives no access, and earlier notifications stop being shown.
        JsonNode before = call(get("/api/notifications?size=100"), w.mobileDev, null, 200);
        long notice = find(before.get("content"), "ticketId", w.mobileTicket).get("id").asLong();
        call(delete("/api/projects/{p}/application-groups/{g}/support-members/{m}", w.p, w.mobile, w.mobileMember),
                w.pa, null, 204);
        assertEquals(Set.of(ownPlain), ids(w, w.mobileDev, "/tickets"));
        call(get("/api/projects/{p}/tickets/{t}", w.p, w.mobileTicket), w.mobileDev, null, 404);
        assertFalse(notifiedTickets(w.mobileDev).contains(w.mobileTicket));
        assertFalse(notifiedTickets(w.mobileDev, "/unread").contains(w.mobileTicket));
        call(patch("/api/notifications/{n}/read", notice), w.mobileDev, null, 404);
    }

    @Test
    void dashboardReportsWorklogsAndExportsCountOnlyVisibleTickets() throws Exception {
        World w = world();
        logWork(w, w.webDev, w.webTicket, "09:00", "12:00");
        assign(w, w.mobileTicket, w.mobileDevId, "assign");
        logWork(w, w.mobileDev, w.mobileTicket, "09:00", "10:00");

        JsonNode mobile = dashboard(w, w.mobileDev);
        assertEquals(1, mobile.get("total").asInt());
        assertEquals(1, mobile.get("incidents").asInt());
        assertEquals(1, mobile.get("assigned").asInt());
        assertEquals(0, mobile.get("unassigned").asInt());
        assertEquals(1.0, mobile.get("totalWorklogHours").asDouble());
        assertEquals(1, mobile.get("developerWorkload").size());
        assertEquals(1, mobile.get("createdOverTime").get(0).get("count").asInt());
        assertEquals(1, mobile.get("byPriority").get("P1").asInt());
        assertEquals(1, dashboard(w, w.webDev).get("total").asInt());
        assertEquals(4, dashboard(w, w.pa).get("total").asInt());
        assertEquals(4.0, dashboard(w, w.pa).get("totalWorklogHours").asDouble());

        JsonNode projectLogs = call(get("/api/projects/{p}/worklogs", w.p), w.mobileDev, null, 200);
        assertEquals(1, projectLogs.get("worklogs").get("totalElements").asInt());
        assertEquals(1.0, projectLogs.get("totalHours").asDouble());
        JsonNode others = call(get("/api/projects/{p}/developers/{d}/worklogs", w.p, w.webDevId), w.mobileDev, null,
                200);
        assertEquals(0, others.get("worklogs").get("totalElements").asInt());

        // Developers have no report permissions by default; a custom role adds them.
        grantExtraRole(w, w.mobileDevId, "REPORT_VIEW", "REPORT_EXPORT");
        assertEquals(Set.of(w.mobileTicket), ids(w, w.mobileDev, "/reports/tickets"));
        String tickets = csv(w, w.mobileDev, "tickets");
        assertTrue(tickets.contains("Mobile crash"));
        assertFalse(tickets.contains("Web outage"));
        assertEquals(2, csv(w, w.mobileDev, "worklogs").split("\r\n").length);
        assertEquals(3, csv(w, w.pa, "worklogs").split("\r\n").length);
        assertEquals(2, csv(w, w.mobileDev, "developer-workload").split("\r\n").length);
        assertEquals(1, call(get("/api/projects/{p}/reports/worklogs", w.p), w.mobileDev, null, 200)
                .get("totalElements").asInt());
        assertEquals(1, call(get("/api/projects/{p}/reports/developer-workload", w.p), w.mobileDev, null, 200)
                .size());
    }

    @Test
    void developersAreOnlyNotifiedAboutTicketsTheyCanOpen() throws Exception {
        World w = world();
        assertEquals(List.of(NotificationType.TICKET_CREATED), sent(w.mobileDevId, w.mobileTicket));
        assertEquals(List.of(), sent(w.mobileDevId, w.webTicket));
        assertEquals(List.of(), sent(w.mobileDevId, w.plainTicket));
        assertEquals(List.of(NotificationType.TICKET_CREATED), sent(w.webDevId, w.webTicket));
        assertEquals(List.of(), sent(w.webDevId, w.mobileTicket));
        assertEquals(List.of(NotificationType.TICKET_CREATED), sent(w.businessId, w.businessTicket));
        assertEquals(Set.of(w.mobileTicket), notifiedTickets(w.mobileDev));
    }

    @Test
    void developersKeepCustomerAccessAndCannotReferenceHiddenIncidents() throws Exception {
        World w = world();
        assertEquals(1, call(get("/api/projects/{p}/customers", w.p), w.mobileDev, null, 200)
                .get("totalElements").asInt());
        grantExtraRole(w, w.mobileDevId, "TICKET_CREATE_INCIDENT", "TICKET_CREATE_PROBLEM", "TICKET_UPDATE");
        long created = ticket(w, w.mobileDev, w.mobile, "Raised by developer", null);
        assertTrue(ids(w, w.mobileDev, "/tickets").contains(created));

        Map<String, Object> problem = new HashMap<>(Map.of("problemDate", "2026-01-05", "summary", "Root cause",
                "description", "Recurring", "usersImpacted", 3, "incidentTicketId", w.webTicket));
        call(post("/api/projects/{p}/problems", w.p), w.mobileDev, problem, 400);

        // A link somebody else set stays valid when the developer saves the problem unchanged.
        long linked = call(post("/api/projects/{p}/problems", w.p), raiser, problem, 201).get("id").asLong();
        assign(w, linked, w.mobileDevId, "assign");
        call(put("/api/projects/{p}/tickets/{t}", w.p, linked), w.mobileDev,
                Map.of("summary", "Root cause", "description", "Updated", "incidentTicketId", w.webTicket), 200);
    }

    // ---- setup and helpers ----

    private World world() throws Exception {
        admin = login("superadmin");
        int n = ++counter;
        long p = call(post("/api/projects"), admin, Map.of("name", "Visibility " + n, "code", "VIS" + n,
                "timeZone", "UTC", "allowOvernightWorklogs", false), 201).get("id").asLong();
        long paId = member(p, "vis-pa" + n, "PROJECT_ADMIN");
        long mobileDevId = member(p, "vis-chaitanya" + n, "DEVELOPER");
        long webDevId = member(p, "vis-saikumar" + n, "DEVELOPER");
        long businessId = member(p, "vis-biz" + n, "BUSINESS_USER");
        assertNotEquals(0, paId);
        String pa = login("vis-pa" + n);
        raiser = ticketRaiser(p, n);

        // The business user is the customer: it appeared when the BUSINESS_USER role was bound.
        long customer = call(get("/api/projects/{p}/customers", p), pa, null, 200).get("content").get(0).get("id")
                .asLong();
        long web = group(p, pa, customer, "Web Application", "WEB");
        long mobile = group(p, pa, customer, "Mobile App", "MOBILE");
        long mobileMember = support(p, pa, mobile, mobileDevId, "SUPPORT_LEAD");
        support(p, pa, web, webDevId, "SUPPORT_MEMBER");

        World w = new World(p, customer, web, mobile, mobileMember, pa, login("vis-chaitanya" + n),
                login("vis-saikumar" + n), login("vis-biz" + n), mobileDevId, webDevId, businessId, 0, 0, 0, 0);
        return new World(p, customer, web, mobile, mobileMember, w.pa, w.mobileDev, w.webDev, w.business,
                mobileDevId, webDevId, businessId, ticket(w, raiser, web, "Web outage", "P2"),
                ticket(w, raiser, mobile, "Mobile crash", "P1"), ticket(w, raiser, null, "No group", "P3"),
                ticket(w, w.business, null, "Business request", "P3"));
    }

    /** Admins can no longer create tickets, so tickets are raised by a staff member whose custom role can. */
    private String ticketRaiser(long projectId, int n) throws Exception {
        String code = "VIS_RAISER_" + n;
        long role = call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", "PROJECT"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes",
                List.of("PROJECT_VIEW", "TICKET_VIEW_ALL", "TICKET_CREATE_INCIDENT", "TICKET_CREATE_PROBLEM",
                        "TICKET_CREATE_ENHANCEMENT", "TICKET_UPDATE")), 200);
        member(projectId, "vis-raiser" + n, code);
        return login("vis-raiser" + n);
    }

    private long member(long projectId, String name, String role) throws Exception {
        long id = call(post("/api/users"), admin,
                Map.of("email", name + "@example.com", "fullName", name, "password", PASSWORD), 201)
                .get("id").asLong();
        call(post("/api/projects/{p}/members", projectId), admin, Map.of("userId", id, "roles", List.of(role)), 201);
        return id;
    }

    /** Adds a new custom role with the given permissions on top of DEVELOPER. */
    private void grantExtraRole(World w, long userId, String... permissions) throws Exception {
        String code = "VIS_EXTRA_" + (++counter);
        long role = call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", "PROJECT"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes", List.of(permissions)), 200);
        call(put("/api/projects/{p}/members/{u}/roles", w.p, userId), admin,
                Map.of("roles", List.of("DEVELOPER", code)), 200);
    }

    private long group(long p, String token, long customer, String name, String code) throws Exception {
        return call(post("/api/projects/{p}/application-groups", p), token,
                Map.of("groupName", name, "groupCode", code, "customerIds", List.of(customer)), 201).get("id")
                .asLong();
    }

    private long support(long p, String token, long group, long userId, String role) throws Exception {
        return call(post("/api/projects/{p}/application-groups/{g}/support-members", p, group), token,
                Map.of("members", List.of(Map.of("userId", userId, "supportRole", role))), 201)
                .get(0).get("id").asLong();
    }

    /** An incident; the priority defaults to P2. */
    private long ticket(World w, String token, Long group, String summary, String priority) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("incidentDate", "2026-01-05", "summary", summary,
                "description", "details", "usersImpacted", 1, "priority", priority == null ? "P2" : priority));
        if (group != null) {
            body.put("customerContext", Map.of("applicationGroupId", group));
        }
        return call(post("/api/projects/{p}/incidents", w.p), token, body, 201).get("id").asLong();
    }

    private void assign(World w, long ticket, long assignee, String action) throws Exception {
        call(post("/api/projects/{p}/tickets/{t}/" + action, w.p, ticket), w.pa, Map.of("assigneeId", assignee), 200);
    }

    private static Map<String, String> worklogBody(String start, String end) {
        return Map.of("workDate", "2026-01-05", "startTime", start, "endTime", end, "description", "analysis");
    }

    private long logWork(World w, String token, long ticket, String start, String end) throws Exception {
        return call(post("/api/projects/{p}/tickets/{t}/worklogs", w.p, ticket), token, worklogBody(start, end), 201)
                .get("id").asLong();
    }

    private static MockMultipartFile textFile() {
        return new MockMultipartFile("file", "notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8));
    }

    private long upload(World w, String token, long ticket) throws Exception {
        return send(multipart("/api/projects/{p}/tickets/{t}/attachments", w.p, ticket).file(textFile()), token, 201)
                .get("id").asLong();
    }

    private Set<Long> ids(World w, String token, String path) throws Exception {
        String url = "/api/projects/" + w.p + path + (path.contains("?") ? "&" : "?") + "size=100";
        Set<Long> ids = new HashSet<>();
        call(get(url), token, null, 200).get("content").forEach(n -> ids.add(n.get("id").asLong()));
        return ids;
    }

    private JsonNode dashboard(World w, String token) throws Exception {
        return call(get("/api/projects/{p}/dashboard", w.p), token, null, 200);
    }

    private String csv(World w, String token, String report) throws Exception {
        MvcResult result = mvc.perform(get("/api/projects/{p}/reports/" + report + "?format=csv", w.p)
                .header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(200, result.getResponse().getStatus());
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** Notification types actually stored for the user about one ticket. */
    private List<NotificationType> sent(long userId, long ticket) {
        return notifications.findAll().stream()
                .filter(n -> n.getUserId() == userId && Objects.equals(n.getTicketId(), ticket))
                .map(Notification::getNotificationType).toList();
    }

    private Set<Long> notifiedTickets(String token) throws Exception {
        return notifiedTickets(token, "");
    }

    private Set<Long> notifiedTickets(String token, String path) throws Exception {
        Set<Long> ids = new HashSet<>();
        for (JsonNode n : call(get("/api/notifications" + path + "?size=100"), token, null, 200).get("content")) {
            if (!n.get("ticketId").isNull()) {
                ids.add(n.get("ticketId").asLong());
            }
        }
        return ids;
    }

    private static JsonNode find(JsonNode array, String field, long value) {
        for (JsonNode n : array) {
            if (!n.get(field).isNull() && n.get(field).asLong() == value) {
                return n;
            }
        }
        return fail("No element with " + field + "=" + value);
    }

    private String login(String username) throws Exception {
        String name = username.equals("superadmin") ? username : username + "@example.com";
        return call(post("/api/auth/login"), null, Map.of("username", name, "password", PASSWORD), 200)
                .get("accessToken").asString();
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String token, Object body, int expected)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return send(request, token, expected);
    }

    private JsonNode send(AbstractMockHttpServletRequestBuilder<?> request, String token, int expected)
            throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mvc.perform(request).andReturn();
        String text = result.getResponse().getContentAsString();
        assertEquals(expected, result.getResponse().getStatus(),
                () -> result.getRequest().getMethod() + " " + result.getRequest().getRequestURI() + " -> " + text);
        return text.isBlank() || !text.stripLeading().matches("(?s)^[\\[{].*") ? json.nullNode() : json.readTree(text);
    }
}
