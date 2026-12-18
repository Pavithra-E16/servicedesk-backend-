package com.sconex.ticketmanagement;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import java.util.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase 2 end to end: customers, customer users, applications, application groups, support teams and
 * the ticket link. Runs through the real security chain on H2 in SQL Server mode (own database name, so
 * it does not share data with the Phase 1 integration test). Set TEST_DB_* to run on SQL Server.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:tms_phase2;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000}",
        "spring.datasource.username=${TEST_DB_USERNAME:sa}",
        "spring.datasource.password=${TEST_DB_PASSWORD:}",
        "spring.datasource.driver-class-name=${TEST_DB_DRIVER:org.h2.Driver}",
        "app.security.jwt-secret=test-secret-test-secret-test-secret-1234",
        "app.bootstrap.admin-username=superadmin",
        "app.bootstrap.admin-password=Passw0rd!",
        "app.scheduler.enabled=false",
        "app.attachments.storage-dir=target/test-attachments-p2" })
@AutoConfigureMockMvc
class Phase2IntegrationTest {

    private static final String PASSWORD = "Passw0rd!";
    private static int counter;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private String admin;
    /** Staff token whose custom role views every ticket and can create and edit: admins are view-only. */
    private String staff;

    /**
     * One project: three developers, four business users and one project admin. Every business user is a customer
     * that appeared automatically: abc is john's, xyz is david's, and mary and sarah have their own.
     */
    private record World(long projectId, String pa, String ravi, String alex, String peter, String john,
            String mary, String david, String sarah, long raviId, long alexId, long peterId, long johnId,
            long maryId, long davidId, long sarahId, long abc, long xyz, long maryCustomer, long sarahCustomer) {
    }

    @BeforeEach
    void setUp() throws Exception {
        admin = login("superadmin");
    }

    // ------------------------------------------------------------------------------------------------

    @Test
    void abcAndXyzExampleEndToEnd() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long usersBefore = call(get("/api/users"), admin, null, 200).get("totalElements").asLong();

        // Customers are the business users: they appeared on their own, one per user, and no account was created.
        long johnAssoc = associate(pa, w, w.abc, w.johnId);
        assertEquals(4, call(get("/api/projects/{p}/customers", w.projectId), pa, null, 200).get("totalElements")
                .asInt());
        assertEquals(usersBefore, call(get("/api/users"), admin, null, 200).get("totalElements").asLong());
        assertEquals(1, call(get("/api/projects/{p}/customers/{c}/users", w.projectId, w.abc), pa, null, 200).size());

        // Applications, groups.
        long portal = app(pa, w, "PORTAL"), adminPortal = app(pa, w, "ADMINPORTAL"), android = app(pa, w, "ANDROID"),
                ios = app(pa, w, "IOS"), erp = app(pa, w, "ERP");
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long mobile = group(pa, w, w.abc, "Mobile Support", "MOBILE");
        long erpGroup = group(pa, w, w.xyz, "ERP Support", "ERP");
        // Group code and name are unique per PROJECT, whichever customer the group is for.
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Web Support", "groupCode", "OTHER", "customerIds", List.of(w.xyz)), 409);
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Another", "groupCode", "web"), 409);

        addApps(pa, w, web, portal, adminPortal);
        addApps(pa, w, mobile, android, ios);
        addApps(pa, w, erpGroup, erp);
        assertEquals(2, call(get("/api/projects/{p}/application-groups/{g}/applications", w.projectId, web), pa,
                null, 200).size());
        // Duplicate active link is rejected.
        call(post("/api/projects/{p}/application-groups/{g}/applications", w.projectId, web), pa,
                Map.of("applicationIds", List.of(portal)), 409);

        // Support teams.
        JsonNode webTeam = addSupport(pa, w, web, member(w.raviId, "SUPPORT_LEAD"), member(w.alexId, null));
        long raviWebMember = webTeam.get(0).get("id").asLong();
        addSupport(pa, w, mobile, member(w.peterId, null), member(w.raviId, null));
        addSupport(pa, w, erpGroup, member(w.alexId, null), member(w.peterId, null));

        // Ravi is on two groups of ABC, Alex on ABC Web and XYZ ERP.
        assertEquals(Set.of("WEB", "MOBILE"), codes(call(get("/api/projects/{p}/support-users/{u}/application-groups",
                w.projectId, w.raviId), pa, null, 200)));
        JsonNode alexGroups = call(get("/api/projects/{p}/support-users/{u}/application-groups", w.projectId,
                w.alexId), pa, null, 200);
        assertEquals(Set.of("WEB", "ERP"), codes(alexGroups));

        // Removing Ravi from Web does not touch Mobile, nor anybody else on Web.
        call(delete("/api/projects/{p}/application-groups/{g}/support-members/{m}", w.projectId, web, raviWebMember),
                pa, null, 204);
        assertEquals(Set.of("MOBILE"), codes(call(get("/api/projects/{p}/support-users/{u}/application-groups",
                w.projectId, w.raviId), pa, null, 200)));
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}/support-members", w.projectId, web), pa,
                null, 200).size());
        assertEquals(2, call(get("/api/projects/{p}/application-groups/{g}/support-members", w.projectId, mobile),
                pa, null, 200).size());
        // History is kept.
        assertEquals(2, call(get("/api/projects/{p}/application-groups/{g}/support-members?includeInactive=true",
                w.projectId, web), pa, null, 200).size());

        // Customer detail returns the whole tree with counts.
        JsonNode abcDetail = call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200);
        assertEquals(1, abcDetail.get("users").size());
        assertEquals(w.johnId, abcDetail.get("user").get("userId").asLong());
        assertEquals(w.johnId, abcDetail.get("customer").get("userId").asLong());
        assertEquals(2, abcDetail.get("customer").get("groupCount").asInt());
        assertEquals(4, abcDetail.get("customer").get("applicationCount").asInt());
        assertEquals(2, abcDetail.get("applicationGroups").size());
        assertEquals(2, abcDetail.get("counts").get("applicationGroups").asInt());
        assertEquals(2, abcDetail.get("applicationGroups").get(0).get("applications").size());
        assertNotNull(johnAssoc);
    }

    @Test
    void customersAppearFromTheBusinessUserRoleAndFollowTheUser() throws Exception {
        World w = world();
        String pa = login(w.pa);
        World other = world();

        // Only users holding BUSINESS_USER in this project are listed, each with its user and counts.
        JsonNode list = call(get("/api/projects/{p}/customers?size=100&sort=customerName,asc", w.projectId), pa,
                null, 200);
        assertEquals(4, list.get("totalElements").asInt());
        Set<Long> userIds = new HashSet<>();
        list.get("content").forEach(c -> {
            userIds.add(c.get("userId").asLong());
            assertEquals("ACTIVE", c.get("status").asString());
            assertEquals(c.get("fullName").asString(), c.get("customerName").asString());
            assertEquals(c.get("username").asString(), c.get("contactEmail").asString());
            assertEquals(0, c.get("groupCount").asInt());
            assertEquals(0, c.get("applicationCount").asInt());
        });
        assertEquals(Set.of(w.johnId, w.maryId, w.davidId, w.sarahId), userIds);
        // Developers and the project admin are not customers; another project's business users are not listed.
        assertFalse(userIds.contains(w.raviId));
        assertEquals(4, call(get("/api/projects/{p}/customers?size=100", other.projectId), login(other.pa), null, 200)
                .get("totalElements").asInt());
        call(get("/api/projects/{p}/customers/{c}", w.projectId, other.abc), pa, null, 404);

        // Search matches name, email and username; sort works on the username.
        assertEquals(1, call(get("/api/projects/{p}/customers?q=" + w.john, w.projectId), pa, null, 200)
                .get("totalElements").asInt());
        assertEquals(1, call(get("/api/projects/{p}/customers?q=" + w.mary + "@example", w.projectId), pa, null, 200)
                .get("totalElements").asInt());
        JsonNode byUsername = call(get("/api/projects/{p}/customers?sort=username,desc", w.projectId), pa, null, 200);
        assertEquals(w.sarahId, byUsername.get("content").get(0).get("userId").asLong());
        call(get("/api/projects/{p}/customers?sort=password,asc", w.projectId), pa, null, 400);

        // The customer code comes from the username, and only the contact details can be edited.
        JsonNode johnCustomer = call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200)
                .get("customer");
        assertEquals(w.john.toUpperCase(Locale.ROOT), johnCustomer.get("customerCode").asString());
        JsonNode edited = call(put("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa,
                Map.of("customerName", "Hacked", "contactEmail", "x@y.co", "description", "Key account",
                        "contactPhone", "123", "address", "Main Street"), 200);
        assertEquals(w.john, edited.get("customerName").asString());
        assertEquals(w.john + "@example.com", edited.get("contactEmail").asString());
        assertEquals("Key account", edited.get("description").asString());
        assertEquals("123", edited.get("contactPhone").asString());

        // Renaming the user and changing the email carries over, and the user's sign-in is untouched.
        call(put("/api/users/{u}", w.johnId), admin, Map.of("email", w.john + "-new@example.com",
                "fullName", "Johnny Renamed"), 200);
        JsonNode synced = call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200)
                .get("customer");
        assertEquals("Johnny Renamed", synced.get("customerName").asString());
        assertEquals(w.john + "-new@example.com", synced.get("contactEmail").asString());
        assertEquals("Johnny Renamed", synced.get("fullName").asString());
        // Two users with the same name still get two customers (names are unique per project).
        long twin = createUser("p2twin" + (++counter));
        call(put("/api/users/{u}", twin), admin, Map.of("email", "p2twin" + counter + "@example.com",
                "fullName", "Johnny Renamed"), 200);
        addMember(w.projectId, twin, "BUSINESS_USER");
        assertEquals(5, call(get("/api/projects/{p}/customers?size=100", w.projectId), pa, null, 200)
                .get("totalElements").asInt());

        // Deactivating the user deactivates the customer and the link; reactivating brings both back.
        call(patch("/api/users/{u}/status", w.maryId), admin, Map.of("active", false), 200);
        assertEquals("INACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.maryCustomer), pa, null,
                200).get("customer").get("status").asString());
        assertEquals("INACTIVE", jdbc.queryForObject("select status from business_customer_users where user_id = ?"
                + " and project_id = ?", String.class, w.maryId, w.projectId));
        assertEquals(0, call(get("/api/projects/{p}/customers?q=" + w.mary + "&status=ACTIVE", w.projectId), pa, null,
                200).get("totalElements").asInt());
        long spare = group(pa, w, w.abc, "Spare", "G1");
        call(post("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.maryCustomer), pa,
                Map.of("groupIds", List.of(spare)), 409);
        call(post("/api/projects/{p}/application-groups/{g}/customers", w.projectId, spare), pa,
                Map.of("customerIds", List.of(w.maryCustomer)), 409);
        call(patch("/api/users/{u}/status", w.maryId), admin, Map.of("active", true), 200);
        assertEquals("ACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.maryCustomer), pa, null,
                200).get("customer").get("status").asString());
        call(post("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.maryCustomer), pa,
                Map.of("groupIds", List.of(spare)), 201);

        // Removing the role (here by removing the member) deactivates; binding it again reuses the same customer.
        call(delete("/api/projects/{p}/members/{u}", w.projectId, w.davidId), admin, null, 204);
        assertEquals("INACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.xyz), pa, null, 200)
                .get("customer").get("status").asString());
        assertEquals(1, jdbc.queryForObject("select count(*) from business_customers where project_id = ? and id = ?",
                Integer.class, w.projectId, w.xyz));
        addMember(w.projectId, w.davidId, "BUSINESS_USER");
        assertEquals(w.xyz, customerOfUser(pa, w.projectId, w.davidId));
        assertEquals("ACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.xyz), pa, null, 200)
                .get("customer").get("status").asString());
        // Changing the roles away from BUSINESS_USER does the same.
        call(put("/api/projects/{p}/members/{u}/roles", w.projectId, w.sarahId), admin,
                Map.of("roles", List.of("DEVELOPER")), 200);
        assertEquals("INACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.sarahCustomer), pa, null,
                200).get("customer").get("status").asString());
        call(put("/api/projects/{p}/members/{u}/roles", w.projectId, w.sarahId), admin,
                Map.of("roles", List.of("DEVELOPER", "BUSINESS_USER")), 200);
        assertEquals("ACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.sarahCustomer), pa, null,
                200).get("customer").get("status").asString());
        Set<String> actions = new HashSet<>();
        call(get("/api/audit-logs?size=100&sort=id,desc"), admin, null, 200).get("content")
                .forEach(l -> actions.add(l.get("action").asString()));
        assertTrue(actions.containsAll(Set.of("CUSTOMER_AUTO_CREATED", "CUSTOMER_AUTO_DEACTIVATED",
                "CUSTOMER_AUTO_ACTIVATED", "CUSTOMER_AUTO_SYNCED")), actions.toString());
    }

    @Test
    void customersAndCustomerUsersCannotBeWrittenByHand() throws Exception {
        World w = world();
        String pa = login(w.pa);
        // No manual creation, deletion, status toggle or association: the endpoints are gone.
        int[] gone = { 404, 405 };
        for (int status : new int[] {
                statusOf(post("/api/projects/{p}/customers", w.projectId), pa,
                        Map.of("customerName", "Manual", "customerCode", "MANUAL")),
                statusOf(post("/api/projects/{p}/customers/{c}/users", w.projectId, w.abc), pa,
                        Map.of("userId", w.maryId)),
                statusOf(put("/api/projects/{p}/customers/{c}/users/{a}", w.projectId, w.abc, 1), pa,
                        Map.of("primary", true)),
                statusOf(delete("/api/projects/{p}/customers/{c}/users/{a}", w.projectId, w.abc, 1), pa, null),
                statusOf(patch("/api/projects/{p}/customers/{c}/status", w.projectId, w.abc), pa,
                        Map.of("status", "INACTIVE")),
                statusOf(delete("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null) }) {
            assertTrue(status == gone[0] || status == gone[1], "expected 404 or 405 but was " + status);
        }
        assertEquals(4, call(get("/api/projects/{p}/customers?size=100", w.projectId), pa, null, 200)
                .get("totalElements").asInt());
        // The permissions that guarded them no longer exist.
        assertEquals(0, jdbc.queryForObject("select count(*) from permissions where code in "
                + "('CUSTOMER_CREATE', 'CUSTOMER_USER_MANAGE')", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from role_permissions rp join permissions p "
                + "on p.id = rp.permission_id where p.code in ('CUSTOMER_CREATE', 'CUSTOMER_USER_MANAGE')",
                Integer.class));

        // Reading the user stays; the search keeps only the support purpose.
        JsonNode users = call(get("/api/projects/{p}/customers/{c}/users", w.projectId, w.abc), pa, null, 200);
        assertEquals(1, users.size());
        assertTrue(users.get(0).get("primary").asBoolean());
        assertEquals(w.johnId, users.get(0).get("userId").asLong());
        JsonNode devs = call(get("/api/projects/{p}/users/search?purpose=SUPPORT&q=ravi", w.projectId), pa, null, 200);
        assertEquals(1, devs.get("totalElements").asInt());
        call(get("/api/projects/{p}/users/search?purpose=CUSTOMER_USER", w.projectId), pa, null, 400);
        call(get("/api/projects/{p}/users/search?purpose=SUPPORT", w.projectId), login(w.john), null, 403);
    }

    @Test
    void aBusinessUserSeesOnlyThemselves() throws Exception {
        World w = world();
        String pa = login(w.pa);
        String john = login(w.john);
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long erpGroup = group(pa, w, w.xyz, "ERP Support", "ERP");
        JsonNode list = call(get("/api/projects/{p}/customers", w.projectId), john, null, 200);
        assertEquals(1, list.get("totalElements").asInt());
        assertEquals(w.johnId, list.get("content").get(0).get("userId").asLong());
        assertEquals(1, list.get("content").get(0).get("groupCount").asInt());
        call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), john, null, 200);
        for (long hidden : List.of(w.xyz, w.maryCustomer, w.sarahCustomer)) {
            call(get("/api/projects/{p}/customers/{c}", w.projectId, hidden), john, null, 404);
        }
        call(get("/api/projects/{p}/application-groups/{g}", w.projectId, web), john, null, 200);
        call(get("/api/projects/{p}/application-groups/{g}", w.projectId, erpGroup), john, null, 404);
        // A business user cannot edit even their own customer.
        call(put("/api/projects/{p}/customers/{c}", w.projectId, w.abc), john, Map.of("description", "x"), 403);
    }

    @Test
    void backfillCreatesCustomersForExistingBusinessUsersWithoutTouchingOthers() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        // An older state: a customer made by hand that several users shared, and a business user with no customer.
        long late = createUser("p2late" + (++counter));
        addMember(w.projectId, late, "BUSINESS_USER");
        long lateCustomer = customerOfUser(pa, w.projectId, late);
        jdbc.update("delete from business_customer_users where user_id = ? and project_id = ?", late, w.projectId);
        jdbc.update("delete from business_customers where id = ?", lateCustomer);
        // Johns's customer gains a second (shared) user the way the manual era allowed.
        jdbc.update("insert into business_customer_users (project_id, customer_id, user_id, is_primary, status, "
                + "created_by, created_date) values (?, ?, ?, 0, 'ACTIVE', ?, current_timestamp)",
                w.projectId, w.abc, w.maryId, w.maryId);
        long customersBefore = jdbc.queryForObject("select count(*) from business_customers where project_id = ?",
                Long.class, w.projectId);

        // The V14 backfill statements, run again.
        String backfill = new String(new org.springframework.core.io.ClassPathResource(
                "db/migration/common/V14__customers_follow_business_users.sql").getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
        for (String statement : backfill.replaceAll("(?m)^--.*$", "").split(";")) {
            if (!statement.isBlank() && !statement.contains("permissions")) {
                jdbc.update(statement);
            }
        }
        assertEquals(customersBefore + 1, jdbc.queryForObject(
                "select count(*) from business_customers where project_id = ?", Long.class, w.projectId));
        long recreated = customerOfUser(pa, w.projectId, late);
        assertEquals("BU-" + late, jdbc.queryForObject("select customer_code from business_customers where id = ?",
                String.class, recreated));
        assertEquals("ACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, recreated), pa, null, 200)
                .get("customer").get("status").asString());
        // Nobody else gained, lost or moved: the shared customer keeps both users and its group.
        assertEquals(2, call(get("/api/projects/{p}/customers/{c}/users", w.projectId, w.abc), pa, null, 200).size());
        assertEquals(w.abc, jdbc.queryForObject("select customer_id from customer_application_groups where"
                + " application_group_id = ? and status = 'ACTIVE'", Long.class, web));
        assertEquals(w.abc, customerOfUser(pa, w.projectId, w.johnId));
        // A shared customer is never renamed after one of its users, and stays active while any user holds the role.
        call(put("/api/users/{u}", w.johnId), admin, Map.of("email", w.john + "@example.com", "fullName", "John New"),
                200);
        assertEquals(w.john, call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200)
                .get("customer").get("customerName").asString());
        call(delete("/api/projects/{p}/members/{u}", w.projectId, w.johnId), admin, null, 204);
        assertEquals("ACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200)
                .get("customer").get("status").asString());
        call(delete("/api/projects/{p}/members/{u}", w.projectId, w.maryId), admin, null, 204);
        assertEquals("INACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200)
                .get("customer").get("status").asString());
    }

    @Test
    void supportTeamRulesLeadAndAtomicBulkAdd() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long mobile = group(pa, w, w.abc, "Mobile Support", "MOBILE");
        String base = "/api/projects/{p}/application-groups/{g}/support-members";

        // One invalid user (a business user) in a bulk request: nothing is saved.
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.raviId, null),
                member(w.johnId, null))), 422);
        assertEquals(0, call(get(base, w.projectId, web), pa, null, 200).size());
        // Unknown id and an inactive user also fail the whole request.
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.raviId, null),
                member(987654, null))), 404);
        long sleeper = createUser("p2sleep" + (++counter));
        addMember(w.projectId, sleeper, "DEVELOPER");
        call(patch("/api/users/{u}/status", sleeper), admin, Map.of("active", false), 200);
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.raviId, null),
                member(sleeper, null))), 422);
        assertEquals(0, call(get(base, w.projectId, web), pa, null, 200).size());
        // The same user twice in one request, and two leads in one request.
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.raviId, null),
                member(w.raviId, null))), 400);
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.raviId, "SUPPORT_LEAD"),
                member(w.alexId, "SUPPORT_LEAD"))), 400);
        assertEquals(0, call(get(base, w.projectId, web), pa, null, 200).size());

        // Valid bulk add, then a duplicate.
        JsonNode team = call(post(base, w.projectId, web), pa, Map.of("members", List.of(
                member(w.raviId, "SUPPORT_LEAD"), member(w.alexId, null))), 201);
        assertEquals(2, team.size());
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.alexId, null))), 409);
        // A second lead is refused on add and moves on update.
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.peterId, "SUPPORT_LEAD"))), 409);
        call(post(base, w.projectId, web), pa, Map.of("members", List.of(member(w.peterId, null))), 201);
        long alexMember = memberId(pa, w, web, w.alexId);
        call(put(base + "/{m}", w.projectId, web, alexMember), pa, Map.of("supportRole", "SUPPORT_LEAD"), 200);
        assertEquals("SUPPORT_LEAD", roleOf(pa, w, web, w.alexId));
        assertEquals("SUPPORT_MEMBER", roleOf(pa, w, web, w.raviId));
        // Another group's team is independent: same user, own role, own lifecycle.
        addSupport(pa, w, mobile, member(w.raviId, "SUPPORT_LEAD"));
        assertEquals("SUPPORT_LEAD", roleOf(pa, w, mobile, w.raviId));
        assertEquals("SUPPORT_MEMBER", roleOf(pa, w, web, w.raviId));
        // A removed member can be re-added and a member from another project's group is not addressable.
        call(delete(base + "/{m}", w.projectId, web, memberId(pa, w, web, w.peterId)), pa, null, 204);
        addSupport(pa, w, web, member(w.peterId, null));
    }

    @Test
    void applicationsAreProjectScopedAndReusable() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long shared = app(pa, w, "SHARED");
        call(post("/api/projects/{p}/applications", w.projectId), pa,
                Map.of("applicationName", "Other", "applicationCode", "shared"), 409);
        long g1 = group(pa, w, w.abc, "G One", "G1");
        long g2 = group(pa, w, w.xyz, "G Two", "G2");
        addApps(pa, w, g1, shared);
        addApps(pa, w, g2, shared);
        JsonNode detail = call(get("/api/projects/{p}/applications/{a}", w.projectId, shared), pa, null, 200);
        assertEquals(2, detail.get("groups").size());
        // An application of another project is invisible and cannot be added.
        World other = world();
        long foreign = app(login(other.pa), other, "FOREIGN");
        call(post("/api/projects/{p}/application-groups/{g}/applications", w.projectId, g1), pa,
                Map.of("applicationIds", List.of(foreign)), 404);
        call(get("/api/projects/{p}/applications/{a}", w.projectId, foreign), pa, null, 404);
        // Removal deactivates only the link; the application stays in the other group.
        JsonNode links = call(get("/api/projects/{p}/application-groups/{g}/applications", w.projectId, g1), pa, null,
                200);
        call(delete("/api/projects/{p}/application-groups/{g}/applications/{a}", w.projectId, g1,
                links.get(0).get("associationId").asLong()), pa, null, 204);
        assertEquals(0, call(get("/api/projects/{p}/application-groups/{g}/applications", w.projectId, g1), pa, null,
                200).size());
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}/applications", w.projectId, g2), pa, null,
                200).size());
        // Deactivated applications cannot be added; search finds by group.
        call(patch("/api/projects/{p}/applications/{a}/status", w.projectId, shared), pa,
                Map.of("status", "INACTIVE"), 200);
        call(post("/api/projects/{p}/application-groups/{g}/applications", w.projectId, g1), pa,
                Map.of("applicationIds", List.of(shared)), 409);
        assertEquals(1, call(get("/api/projects/{p}/applications?groupId={g}", w.projectId, g2), pa, null, 200)
                .get("totalElements").asInt());
    }

    @Test
    void crossProjectAndPermissionEnforcement() throws Exception {
        World a = world();
        World b = world();
        String paA = login(a.pa);
        String paB = login(b.pa);
        long group = group(paA, a, a.abc, "Web Support", "WEB");
        addSupport(paA, a, group, member(a.raviId, null));

        // Project B's admin has no access to project A, and project A ids do not resolve through project B.
        call(get("/api/projects/{p}/customers", a.projectId), paB, null, 403);
        call(get("/api/projects/{p}/customers/{c}", b.projectId, a.abc), paB, null, 404);
        call(get("/api/projects/{p}/application-groups/{g}", b.projectId, group), paB, null, 404);
        call(put("/api/projects/{p}/application-groups/{g}", b.projectId, group), paB,
                Map.of("groupName", "x", "groupCode", "XX"), 404);
        call(get("/api/projects/{p}/application-groups/{g}/support-members", b.projectId, group), paB, null, 404);
        call(post("/api/projects/{p}/application-groups/{g}/support-members", b.projectId, group), paB,
                Map.of("members", List.of(member(b.raviId, null))), 404);
        // A support user of another project cannot be put on a group of this project.
        call(post("/api/projects/{p}/application-groups/{g}/support-members", a.projectId, group), paA,
                Map.of("members", List.of(member(b.raviId, null))), 422);
        call(get("/api/projects/{p}/customers", a.projectId), null, null, 401);

        // Developers read support teams but change nothing; business users do not see support teams.
        String dev = login(a.ravi);
        call(get("/api/projects/{p}/customers", a.projectId), dev, null, 200);
        call(get("/api/projects/{p}/application-groups/{g}/support-members", a.projectId, group), dev, null, 200);
        call(put("/api/projects/{p}/customers/{c}", a.projectId, a.abc), dev, Map.of("description", "Nope"), 403);
        call(post("/api/projects/{p}/application-groups/{g}/support-members", a.projectId, group), dev,
                Map.of("members", List.of(member(a.alexId, null))), 403);
        call(post("/api/projects/{p}/applications", a.projectId), dev,
                Map.of("applicationName", "Nope", "applicationCode", "NOPE"), 403);
        String biz = login(a.john);
        call(get("/api/projects/{p}/application-groups/{g}/support-members", a.projectId, group), biz, null, 403);
        call(put("/api/projects/{p}/customers/{c}", a.projectId, a.abc), biz, Map.of("description", "Nope"), 403);

        // Business users see only themselves.
        associate(paA, a, a.abc, a.johnId);
        assertEquals(1, call(get("/api/projects/{p}/customers", a.projectId), biz, null, 200)
                .get("totalElements").asInt());
        call(get("/api/projects/{p}/customers/{c}", a.projectId, a.abc), biz, null, 200);
        call(get("/api/projects/{p}/customers/{c}", a.projectId, a.xyz), biz, null, 404);
        call(get("/api/projects/{p}/customers/{c}/application-groups", a.projectId, a.xyz), biz, null, 404);
        long xyzGroup = group(paA, a, a.xyz, "ERP", "ERP");
        call(get("/api/projects/{p}/application-groups/{g}", a.projectId, xyzGroup), biz, null, 404);
        JsonNode detail = call(get("/api/projects/{p}/customers/{c}", a.projectId, a.abc), biz, null, 200);
        assertTrue(detail.get("applicationGroups").get(0).get("supportMembers").isNull());
        // Hiding is enforced for applications too.
        long hidden = app(paA, a, "HIDDEN");
        addApps(paA, a, xyzGroup, hidden);
        call(get("/api/projects/{p}/applications/{a}", a.projectId, hidden), biz, null, 404);
        assertEquals(0, call(get("/api/projects/{p}/applications", a.projectId), biz, null, 200)
                .get("totalElements").asInt());
    }

    @Test
    void ticketsCanCarryCustomerClassificationAndStayBackwardCompatible() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long johnAssoc = associate(pa, w, w.abc, w.johnId);
        long maryAssoc = associate(pa, w, w.maryCustomer, w.maryId);
        long davidAssoc = associate(pa, w, w.xyz, w.davidId);
        long portal = app(pa, w, "PORTAL"), erp = app(pa, w, "ERP");
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long erpGroup = group(pa, w, w.xyz, "ERP Support", "ERP");
        addApps(pa, w, web, portal);
        addApps(pa, w, erpGroup, erp);
        addSupport(pa, w, web, member(w.raviId, "SUPPORT_LEAD"), member(w.alexId, null));
        String john = login(w.john);

        // Existing behaviour: no classification at all.
        JsonNode plain = incident(w, john, null, 201);
        assertTrue(plain.get("customerContext").isNull());

        // A classified incident; the customer is derived from the group.
        JsonNode ok = incident(w, john, Map.of("applicationGroupId", web, "applicationId", portal,
                "customerUserId", johnAssoc), 201);
        assertEquals(w.abc, ok.get("customerContext").get("customerId").asLong());
        assertEquals("Web Support", ok.get("customerContext").get("applicationGroupName").asString());
        assertEquals("App PORTAL", ok.get("customerContext").get("applicationName").asString());

        // Every inconsistent combination is rejected.
        incident(w, john, Map.of("customerId", w.xyz, "applicationGroupId", web), 400);
        incident(w, john, Map.of("applicationGroupId", web, "applicationId", erp), 400);
        incident(w, john, Map.of("applicationGroupId", erpGroup), 400);
        incident(w, john, Map.of("customerId", w.abc, "customerUserId", davidAssoc), 400);
        incident(w, john, Map.of("applicationId", portal), 400);
        incident(w, john, Map.of("customerId", 987654), 400);
        // Customer user, support team and ticket numbering still work.
        JsonNode viaMary = incident(w, login(w.mary), Map.of("customerId", w.maryCustomer, "customerUserId", maryAssoc), 201);
        assertEquals(maryAssoc, viaMary.get("customerContext").get("customerUserId").asLong());
        long ticketId = ok.get("id").asLong();
        String dev = login(w.ravi);
        JsonNode team = call(get("/api/projects/{p}/tickets/{t}/support-team", w.projectId, ticketId), dev, null, 200);
        assertEquals(2, team.size());
        assertEquals(0, call(get("/api/projects/{p}/tickets/{t}/support-team", w.projectId,
                plain.get("id").asLong()), pa, null, 200).size());
        // Without a group the ticket is not one of the developer's.
        call(get("/api/projects/{p}/tickets/{t}/support-team", w.projectId, plain.get("id").asLong()), dev, null,
                404);
        call(get("/api/projects/{p}/tickets/{t}/support-team", w.projectId, ticketId), john, null, 403);
        // The group's team can be assigned as before.
        call(post("/api/projects/{p}/tickets/{t}/assign", w.projectId, ticketId), dev, Map.of(), 200);
        call(post("/api/projects/{p}/tickets/{t}/reassign", w.projectId, ticketId), dev,
                Map.of("assigneeId", w.alexId), 200);

        // Update: replace and clear the classification.
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, viaMary.get("id").asLong()), staff,
                Map.of("summary", "Outage", "description", "Service down",
                        "customerContext", Map.of("applicationGroupId", web)), 200);
        JsonNode cleared = call(put("/api/projects/{p}/tickets/{t}", w.projectId, viaMary.get("id").asLong()), staff,
                Map.of("summary", "Outage", "description", "Service down", "customerContext", Map.of()), 200);
        assertTrue(cleared.get("customerContext").isNull());

        // Deactivating the business user deactivates the customer: existing tickets keep their classification,
        // new classification is refused.
        call(patch("/api/users/{u}/status", w.johnId), admin, Map.of("active", false), 200);
        incident(w, staff, Map.of("applicationGroupId", web), 409);
        incident(w, staff, null, 201);
        assertEquals(w.john, call(get("/api/projects/{p}/tickets/{t}", w.projectId, ticketId), dev, null, 200)
                .get("customerContext").get("customerName").asString());
    }

    @Test
    void changesAreAudited() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long group = group(pa, w, w.abc, "Web Support", "WEB");
        addSupport(pa, w, group, member(w.raviId, null));
        JsonNode logs = call(get("/api/audit-logs?size=100&sort=id,desc"), admin, null, 200).get("content");
        Set<String> actions = new HashSet<>();
        logs.forEach(l -> actions.add(l.get("action").asString()));
        assertTrue(actions.containsAll(Set.of("CUSTOMER_AUTO_CREATED", "APPLICATION_GROUP_CREATED",
                "SUPPORT_MEMBER_ADDED")), actions.toString());
    }

    @Test
    void theDatabaseItselfRefusesASecondActiveLeadAndCrossProjectLinks() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        addSupport(pa, w, web, member(w.raviId, "SUPPORT_LEAD"), member(w.alexId, null));
        // Bypass the service: a second active lead must violate the unique index.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                "update application_group_support_members set support_role = 'SUPPORT_LEAD' "
                        + "where application_group_id = ? and support_user_id = ?", web, w.alexId));
        // An inactive lead does not count.
        long raviMember = memberId(pa, w, web, w.raviId);
        call(delete("/api/projects/{p}/application-groups/{g}/support-members/{m}", w.projectId, web, raviMember),
                pa, null, 204);
        assertEquals(1, jdbc.update("update application_group_support_members set support_role = 'SUPPORT_LEAD' "
                + "where application_group_id = ? and support_user_id = ?", web, w.alexId));
        // An assignment can never point at a customer or group of another project, and there is one row per pair.
        World other = world();
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into customer_application_groups (project_id, customer_id, application_group_id, status,"
                        + " created_by, created_date) values (?, ?, ?, 'ACTIVE', 1, current_timestamp)",
                other.projectId, w.abc, web));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into customer_application_groups (project_id, customer_id, application_group_id, status,"
                        + " created_by, created_date) values (?, ?, ?, 'ACTIVE', 1, current_timestamp)",
                w.projectId, w.abc, web));
    }

    // ---- ticket form application options (no CUSTOMER_VIEW / APPLICATION_VIEW needed) -----------------------

    /** A project member whose only permissions are those needed to raise and see their own incidents. */
    private long ticketOnlyUser(World w, String name) throws Exception {
        String code = "FORM_ONLY_" + (++counter);
        long role = call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", "PROJECT"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes",
                List.of("PROJECT_VIEW", "TICKET_VIEW_OWN", "TICKET_CREATE_INCIDENT")), 200);
        long id = createUser(name);
        call(post("/api/projects/{p}/members", w.projectId), admin, Map.of("userId", id, "roles", List.of(code)), 201);
        return id;
    }

    @Test
    void ticketFormOptionsNeedNoCustomerOrApplicationPermission() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long portal = app(pa, w, "PORTAL"), legacy = app(pa, w, "LEGACY"), erp = app(pa, w, "ERP");
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long old = group(pa, w, w.abc, "Old Support", "OLD");
        long erpGroup = group(pa, w, w.xyz, "ERP Support", "ERP");
        addApps(pa, w, web, portal, legacy);
        addApps(pa, w, old, portal);
        addApps(pa, w, erpGroup, erp);
        String name = "formonly" + (counter + 1);
        long userId = ticketOnlyUser(w, name);
        String user = login(name);

        // The caller holds no customer role, so give them an older-style link to ABC straight in the database.
        jdbc.update("insert into business_customer_users (project_id, customer_id, user_id, is_primary, status, "
                + "created_by, created_date) values (?, ?, ?, 0, 'ACTIVE', ?, current_timestamp)",
                w.projectId, w.abc, userId, userId);
        long userAssoc = associate(pa, w, w.abc, userId);

        // The existing customer endpoints stay closed to this caller.
        call(get("/api/projects/{p}/customers", w.projectId), user, null, 403);
        call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), user, null, 403);

        // Only ABC's groups, with the caller's own association id.
        JsonNode options = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), user, null,
                200);
        Set<Long> groupIds = new HashSet<>();
        options.forEach(o -> {
            groupIds.add(o.get("groupId").asLong());
            assertEquals(w.abc, o.get("customerId").asLong());
            assertEquals(w.john, o.get("customerName").asString());
            assertEquals(userAssoc, o.get("customerUserId").asLong());
        });
        assertEquals(Set.of(web, old), groupIds);

        // Inactive applications, inactive associations and inactive groups disappear.
        call(patch("/api/projects/{p}/applications/{a}/status", w.projectId, legacy), pa,
                Map.of("status", "INACTIVE"), 200);
        call(patch("/api/projects/{p}/application-groups/{g}/status", w.projectId, old), pa,
                Map.of("status", "INACTIVE"), 200);
        options = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), user, null, 200);
        assertEquals(1, options.size());
        assertEquals(web, options.get(0).get("groupId").asLong());
        assertEquals("Web Support", options.get(0).get("groupName").asString());
        assertEquals(1, options.get(0).get("applications").size());
        assertEquals(portal, options.get(0).get("applications").get(0).get("applicationId").asLong());
        assertEquals("App PORTAL", options.get(0).get("applications").get(0).get("applicationName").asString());

        // A valid context works, and the caller's association is filled in when omitted.
        JsonNode created = incident(w, user, Map.of("applicationGroupId", web, "applicationId", portal), 201);
        assertEquals(userAssoc, created.get("customerContext").get("customerUserId").asLong());
        assertEquals(w.abc, created.get("customerContext").get("customerId").asLong());
        // ... and can be edited with the same rule.
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, created.get("id").asLong()), user,
                Map.of("summary", "Outage", "description", "Service down",
                        "customerContext", Map.of("applicationGroupId", web)), 200);

        // Another customer's group, an application outside the group, and an inactive group are refused.
        incident(w, user, Map.of("applicationGroupId", erpGroup), 400);
        incident(w, user, Map.of("customerId", w.xyz), 400);
        incident(w, user, Map.of("applicationGroupId", web, "applicationId", erp), 400);
        incident(w, user, Map.of("applicationGroupId", web, "applicationId", legacy), 400);
        incident(w, user, Map.of("applicationGroupId", old), 409);
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, created.get("id").asLong()), user,
                Map.of("summary", "Outage", "description", "Service down",
                        "customerContext", Map.of("applicationGroupId", erpGroup)), 400);
    }

    @Test
    void ticketFormOptionsForStaffFollowTheTicketListRule() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long portal = app(pa, w, "PORTAL"), erp = app(pa, w, "ERP");
        long web = group(pa, w, w.abc, "Web Support", "WEB");
        long mobile = group(pa, w, w.abc, "Mobile Support", "MOBILE");
        long erpGroup = group(pa, w, w.xyz, "ERP Support", "ERP");
        addApps(pa, w, web, portal);
        addApps(pa, w, erpGroup, erp);
        addSupport(pa, w, web, member(w.raviId, null));
        // Developers cannot raise tickets by default, so give Ravi the create permission on top.
        String extra = "FORM_STAFF_" + (++counter);
        long role = call(post("/api/roles"), admin, Map.of("code", extra, "name", extra, "scope", "PROJECT"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes",
                List.of("TICKET_CREATE_INCIDENT")), 200);
        call(put("/api/projects/{p}/members/{u}/roles", w.projectId, w.raviId), admin,
                Map.of("roles", List.of("DEVELOPER", extra)), 200);

        // TICKET_VIEW_ALL: every active group; not a customer user, so customerUserId is null.
        JsonNode all = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), staff, null, 200);
        assertEquals(3, all.size());
        all.forEach(o -> assertTrue(o.get("customerUserId").isNull()));
        // TICKET_VIEW_GROUP: only the groups the developer supports.
        String dev = login(w.ravi);
        JsonNode mine = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), dev, null, 200);
        assertEquals(1, mine.size());
        assertEquals(web, mine.get(0).get("groupId").asLong());
        incident(w, dev, Map.of("applicationGroupId", web, "applicationId", portal), 201);
        incident(w, dev, Map.of("applicationGroupId", mobile), 400);
        incident(w, dev, Map.of("applicationGroupId", erpGroup), 400);
        call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), null, null, 401);
    }

    // ---- project-level groups assigned to business users ---------------------------------------------------

    private long projectGroup(String token, World w, String name, String code) throws Exception {
        return call(post("/api/projects/{p}/application-groups", w.projectId), token,
                Map.of("groupName", name, "groupCode", code), 201).get("id").asLong();
    }

    private JsonNode assignCustomers(String token, World w, long group, int expected, long... customers)
            throws Exception {
        List<Long> ids = new ArrayList<>();
        for (long c : customers) {
            ids.add(c);
        }
        return call(post("/api/projects/{p}/application-groups/{g}/customers", w.projectId, group), token,
                Map.of("customerIds", ids), expected);
    }

    private Set<Long> optionGroups(World w, String token) throws Exception {
        Set<Long> out = new HashSet<>();
        call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), token, null, 200)
                .forEach(o -> out.add(o.get("groupId").asLong()));
        return out;
    }

    @Test
    void oneGroupIsCreatedOnceAndAssignedToManyUsersWhoCanHaveManyGroups() throws Exception {
        World w = world();
        String pa = login(w.pa), john = login(w.john), david = login(w.david);
        long portal = app(pa, w, "PORTAL");

        // Created once at project level, no customer involved.
        JsonNode created = call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Web Support", "groupCode", "web", "description", "d"), 201);
        long web = created.get("id").asLong();
        assertEquals("WEB", created.get("groupCode").asString());
        assertEquals(0, created.get("customerCount").asInt());
        assertFalse(created.has("customerId"));
        assertFalse(created.has("customerName"));
        addApps(pa, w, web, portal);
        addSupport(pa, w, web, member(w.raviId, "SUPPORT_LEAD"));

        // Nobody sees it on the ticket form until it is assigned.
        assertEquals(Set.of(), optionGroups(w, john));
        call(get("/api/projects/{p}/application-groups/{g}", w.projectId, web), john, null, 404);

        // Assign to two business users at once.
        JsonNode assigned = assignCustomers(pa, w, web, 201, w.abc, w.xyz);
        assertEquals(2, assigned.size());
        assertEquals(Set.of(w.abc, w.xyz), idSet(assigned, "customerId"));
        assertEquals(Set.of(w.johnId, w.davidId), idSet(assigned, "userId"));
        // The username of an account is its e-mail address.
        assertEquals(Set.of(w.john + "@example.com", w.david + "@example.com"), usernames(assigned));
        assertEquals("ACTIVE", assigned.get(0).get("status").asString());
        assertFalse(assigned.get(0).get("assignedDate").isNull());
        assertEquals(2, call(get("/api/projects/{p}/application-groups/{g}", w.projectId, web), pa, null, 200)
                .get("group").get("customerCount").asInt());

        // Both see the group (and its applications) on the form, each with their own customer.
        for (String token : List.of(john, david)) {
            JsonNode options = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), token,
                    null, 200);
            assertEquals(1, options.size());
            assertEquals(web, options.get(0).get("groupId").asLong());
            assertEquals(portal, options.get(0).get("applications").get(0).get("applicationId").asLong());
        }
        // Staff see one option per (group, customer) pair.
        JsonNode staffOptions = call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), staff, null, 200);
        assertEquals(2, staffOptions.size());
        assertEquals(Set.of(w.abc, w.xyz), idSet(staffOptions, "customerId"));

        // A business user sees only themselves among the group's users, and may open the group.
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}/customers", w.projectId, web), john, null,
                200).size());
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}", w.projectId, web), john, null, 200)
                .get("group").get("customerCount").asInt());
        call(get("/api/projects/{p}/application-groups/{g}", w.projectId, web), john, null, 200);

        // One user, many groups: assign a second group from the user side.
        long mobile = projectGroup(pa, w, "Mobile Support", "MOBILE");
        JsonNode groupsOfJohn = call(post("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.abc),
                pa, Map.of("groupIds", List.of(mobile)), 201);
        assertEquals(mobile, groupsOfJohn.get(0).get("id").asLong());
        assertEquals(Set.of(web, mobile), optionGroups(w, john));
        assertEquals(Set.of(web), optionGroups(w, david));
        assertEquals(2, call(get("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.abc), pa, null,
                200).get("totalElements").asInt());
        assertEquals(1, call(get("/api/projects/{p}/application-groups?customerId=" + w.xyz, w.projectId), pa, null,
                200).get("totalElements").asInt());
        assertEquals(2, call(get("/api/projects/{p}/application-groups", w.projectId), pa, null, 200)
                .get("totalElements").asInt());
        // The business user's own list only holds their groups.
        assertEquals(2, call(get("/api/projects/{p}/application-groups", w.projectId), john, null, 200)
                .get("totalElements").asInt());
        assertEquals(1, call(get("/api/projects/{p}/application-groups", w.projectId), david, null, 200)
                .get("totalElements").asInt());
        call(get("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.abc), david, null, 404);

        // Customer counts follow the links.
        JsonNode abc = call(get("/api/projects/{p}/customers/{c}", w.projectId, w.abc), pa, null, 200);
        assertEquals(2, abc.get("customer").get("groupCount").asInt());
        assertEquals(1, abc.get("customer").get("applicationCount").asInt());
        assertEquals(2, abc.get("applicationGroups").size());
        assertEquals(1, call(get("/api/projects/{p}/customers/{c}", w.projectId, w.xyz), pa, null, 200)
                .get("customer").get("groupCount").asInt());

        // Business users cannot assign or unassign.
        call(post("/api/projects/{p}/application-groups/{g}/customers", w.projectId, web), john,
                Map.of("customerIds", List.of(w.abc)), 403);
        call(delete("/api/projects/{p}/application-groups/{g}/customers/{c}", w.projectId, web, w.abc), john, null,
                403);
    }

    @Test
    void assigningTwiceIsRefusedAllOrNothingAndUnassignThenAssignReactivates() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = projectGroup(pa, w, "Web Support", "WEB");
        assignCustomers(pa, w, web, 201, w.abc);

        // A duplicate is a 409 and, being all-or-nothing, the valid customer in the same request is not assigned.
        assignCustomers(pa, w, web, 409, w.abc);
        assignCustomers(pa, w, web, 409, w.maryCustomer, w.abc);
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}/customers", w.projectId, web), pa, null,
                200).size());
        call(post("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.abc), pa,
                Map.of("groupIds", List.of(web)), 409);
        // Unknown ids and customers of another project are refused as a whole.
        assignCustomers(pa, w, web, 404, w.maryCustomer, 987654);
        World other = world();
        assignCustomers(pa, w, web, 404, other.abc);
        assertEquals(1, call(get("/api/projects/{p}/application-groups/{g}/customers?includeInactive=true",
                w.projectId, web), pa, null, 200).size());

        // Unassign keeps the row, hides it from the default list and from the form.
        call(delete("/api/projects/{p}/application-groups/{g}/customers/{c}", w.projectId, web, w.abc), pa, null, 204);
        call(delete("/api/projects/{p}/application-groups/{g}/customers/{c}", w.projectId, web, w.abc), pa, null, 204);
        assertEquals(0, call(get("/api/projects/{p}/application-groups/{g}/customers", w.projectId, web), pa, null,
                200).size());
        JsonNode all = call(get("/api/projects/{p}/application-groups/{g}/customers?includeInactive=true",
                w.projectId, web), pa, null, 200);
        assertEquals(1, all.size());
        assertEquals("INACTIVE", all.get(0).get("status").asString());
        assertEquals(Set.of(), optionGroups(w, login(w.john)));
        call(delete("/api/projects/{p}/application-groups/{g}/customers/{c}", w.projectId, web, w.maryCustomer), pa,
                null, 404);

        // Assigning again reactivates the same row: still one row for the pair.
        JsonNode again = assignCustomers(pa, w, web, 201, w.abc);
        assertEquals(all.get(0).get("id").asLong(), again.get(0).get("id").asLong());
        assertEquals("ACTIVE", again.get(0).get("status").asString());
        assertEquals(1, jdbc.queryForObject("select count(*) from customer_application_groups where"
                + " application_group_id = ? and customer_id = ?", Integer.class, web, w.abc));
        assertEquals(Set.of(web), optionGroups(w, login(w.john)));

        // An inactive group cannot be assigned, and an inactive group disappears from every user's form.
        long old = projectGroup(pa, w, "Old", "OLD");
        call(patch("/api/projects/{p}/application-groups/{g}/status", w.projectId, old), pa,
                Map.of("status", "INACTIVE"), 200);
        assignCustomers(pa, w, old, 409, w.abc);
        call(patch("/api/projects/{p}/application-groups/{g}/status", w.projectId, web), pa,
                Map.of("status", "INACTIVE"), 200);
        assertEquals(Set.of(), optionGroups(w, login(w.john)));
    }

    @Test
    void anUnassignedUserCannotUseTheGroupAndExistingTicketsStayReadable() throws Exception {
        World w = world();
        String pa = login(w.pa), john = login(w.john), david = login(w.david), ravi = login(w.ravi);
        long portal = app(pa, w, "PORTAL");
        long web = projectGroup(pa, w, "Web Support", "WEB");
        addApps(pa, w, web, portal);
        addSupport(pa, w, web, member(w.raviId, null));
        assignCustomers(pa, w, web, 201, w.abc, w.xyz);

        // Raising a ticket: the customer is derived because the caller has exactly one customer.
        JsonNode viaJohn = incident(w, john, Map.of("applicationGroupId", web, "applicationId", portal), 201);
        JsonNode viaDavid = incident(w, david, Map.of("applicationGroupId", web, "applicationId", portal), 201);
        assertEquals(w.abc, viaJohn.get("customerContext").get("customerId").asLong());
        assertEquals(w.xyz, viaDavid.get("customerContext").get("customerId").asLong());
        // Staff must say which customer when the group has several; naming one that is not assigned is refused.
        incident(w, staff, Map.of("applicationGroupId", web), 400);
        incident(w, staff, Map.of("customerId", w.abc, "applicationGroupId", web), 201);
        incident(w, staff, Map.of("customerId", w.maryCustomer, "applicationGroupId", web), 400);
        // A business user cannot raise a ticket for somebody else's customer through the shared group.
        incident(w, john, Map.of("customerId", w.xyz, "applicationGroupId", web), 400);

        // One support member, added once, sees the tickets of every assigned user.
        Set<Long> visibleToRavi = new HashSet<>();
        call(get("/api/projects/{p}/tickets?size=100", w.projectId), ravi, null, 200).get("content")
                .forEach(t -> visibleToRavi.add(t.get("id").asLong()));
        assertTrue(visibleToRavi.containsAll(Set.of(viaJohn.get("id").asLong(), viaDavid.get("id").asLong())));

        // Unassigning David: new tickets are refused, the old one is untouched and still editable as it is.
        call(delete("/api/projects/{p}/application-groups/{g}/customers/{c}", w.projectId, web, w.xyz), pa, null, 204);
        incident(w, david, Map.of("applicationGroupId", web), 400);
        incident(w, david, Map.of("customerId", w.xyz, "applicationGroupId", web), 400);
        incident(w, john, Map.of("applicationGroupId", web), 201);
        long davidTicket = viaDavid.get("id").asLong();
        JsonNode read = call(get("/api/projects/{p}/tickets/{t}", w.projectId, davidTicket), david, null, 200);
        assertEquals(web, read.get("customerContext").get("applicationGroupId").asLong());
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, davidTicket), david,
                Map.of("summary", "Edited", "description", "Still fine",
                        "customerContext", Map.of("customerId", w.xyz, "applicationGroupId", web,
                                "applicationId", portal, "customerUserId",
                                viaDavid.get("customerContext").get("customerUserId").asLong())), 200);
        assertEquals(web, jdbc.queryForObject("select application_group_id from tickets where id = ?", Long.class,
                davidTicket));
        // But it cannot be re-pointed at a group the customer does not have.
        long other = projectGroup(pa, w, "Other", "OTHER");
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, davidTicket), david,
                Map.of("summary", "Edited", "description", "Still fine",
                        "customerContext", Map.of("customerId", w.xyz, "applicationGroupId", other)), 400);
        // The database agrees: a ticket cannot name a group its customer is not assigned to.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                "update tickets set application_group_id = ? where id = ?", other, davidTicket));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
                "update tickets set customer_id = ? where id = ?", w.maryCustomer, davidTicket));

        // Re-assigning brings the user back to the form.
        assignCustomers(pa, w, web, 201, w.xyz);
        incident(w, david, Map.of("applicationGroupId", web), 201);
    }

    @Test
    void projectRolesHoldNoGlobalPermissionsAndTheirMatrixCanBeSaved() throws Exception {
        // PROJECT_ADMIN keeps its global permission codes: the frontend menus are built from them.
        assertEquals(1, jdbc.queryForObject("select count(*) from role_permissions rp"
                + " join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id"
                + " where r.code = 'PROJECT_ADMIN' and p.code = 'ROLE_MANAGE'", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from role_permissions rp"
                + " join roles r on r.id = rp.role_id join permissions p on p.id = rp.permission_id"
                + " where r.code = 'SUPER_ADMIN' and p.code = 'ROLE_MANAGE'", Integer.class));

        long projectAdmin = 0, superAdmin = 0;
        List<String> original = new ArrayList<>(), superCodes = new ArrayList<>();
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            List<String> codes = new ArrayList<>();
            r.get("permissions").forEach(n -> codes.add(n.asString()));
            if ("PROJECT_ADMIN".equals(r.get("code").asString())) {
                projectAdmin = r.get("id").asLong();
                original = codes;
            } else if ("SUPER_ADMIN".equals(r.get("code").asString())) {
                superAdmin = r.get("id").asLong();
                superCodes = codes;
            }
        }
        // Saving PROJECT_ADMIN with every Delete permission removed succeeds (the role is shared, so restore it).
        List<String> globals = jdbc.queryForList("select code from permissions where scope = 'GLOBAL'", String.class);
        // The matrix never submits global permissions for a project role.
        original = original.stream().filter(c -> !globals.contains(c)).toList();
        List<String> withoutDelete = original.stream().filter(c -> !c.contains("DELETE")).toList();
        assertTrue(withoutDelete.size() < original.size());
        try {
            call(put("/api/roles/{r}/permissions", projectAdmin), admin, Map.of("permissionCodes", withoutDelete),
                    200);
        } finally {
            call(put("/api/roles/{r}/permissions", projectAdmin), admin, Map.of("permissionCodes", original), 200);
        }
        // The save did not strip PROJECT_ADMIN's global codes.
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            if ("PROJECT_ADMIN".equals(r.get("code").asString())) {
                List<String> now = new ArrayList<>();
                r.get("permissions").forEach(n -> now.add(n.asString()));
                assertTrue(now.contains("ROLE_MANAGE") && now.contains("AUDIT_VIEW"));
            }
        }
        // SUPER_ADMIN can still not lose ROLE_MANAGE.
        List<String> withoutRoleManage = superCodes.stream().filter(c -> !c.equals("ROLE_MANAGE")).toList();
        call(put("/api/roles/{r}/permissions", superAdmin), admin, Map.of("permissionCodes", withoutRoleManage), 403);
    }

    @Test
    void adminsCannotCreateOrEditTicketsEvenOnesTheyRaisedBeforeTheyBecameViewOnly() throws Exception {
        World w = world();
        String pa = login(w.pa), john = login(w.john);
        JsonNode created = incident(w, john, null, 201);
        long id = created.get("id").asLong();
        Map<String, Object> edit = Map.of("summary", "Changed", "description", "Changed");
        incident(w, pa, null, 403);
        incident(w, admin, null, 403);
        // A NEW ticket an admin raised while admins could create: make the admin its creator directly.
        jdbc.update("update tickets set created_by = (select id from users where email = ?) where id = ?",
                w.pa + "@example.com", id);
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, id), pa, edit, 403);
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, id), admin, edit, 403);
        // Viewing still works, and the business user still edits their own NEW ticket.
        call(get("/api/projects/{p}/tickets/{t}", w.projectId, id), pa, null, 200);
        call(get("/api/projects/{p}/tickets", w.projectId), pa, null, 200);
        long own = incident(w, john, null, 201).get("id").asLong();
        call(put("/api/projects/{p}/tickets/{t}", w.projectId, own), john, edit, 200);
        // The form options need a create or edit permission, which admins no longer hold.
        call(get("/api/projects/{p}/ticket-form/application-options", w.projectId), pa, null, 403);
    }

    @Test
    void linksOutliveTheBusinessRoleAndComeBackWithIt() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = projectGroup(pa, w, "Web Support", "WEB");
        assignCustomers(pa, w, web, 201, w.abc, w.xyz);

        // Removing David's role makes the customer INACTIVE; the link stays but is unusable.
        call(delete("/api/projects/{p}/members/{u}", w.projectId, w.davidId), admin, null, 204);
        assertEquals("INACTIVE", call(get("/api/projects/{p}/customers/{c}", w.projectId, w.xyz), pa, null, 200)
                .get("customer").get("status").asString());
        assertEquals("ACTIVE", jdbc.queryForObject("select status from customer_application_groups where"
                + " application_group_id = ? and customer_id = ?", String.class, web, w.xyz));
        assertEquals(Set.of(w.abc), idSet(call(get("/api/projects/{p}/ticket-form/application-options", w.projectId),
                staff, null, 200), "customerId"));
        assertEquals(1, call(get("/api/projects/{p}/customers/{c}/application-groups", w.projectId, w.xyz), pa, null,
                200).get("totalElements").asInt());
        assignCustomers(pa, w, web, 409, w.xyz);

        // Binding the role again: the same customer returns and sees the same group.
        addMember(w.projectId, w.davidId, "BUSINESS_USER");
        assertEquals(Set.of(w.abc, w.xyz), idSet(call(get("/api/projects/{p}/ticket-form/application-options",
                w.projectId), staff, null, 200), "customerId"));
        assertEquals(Set.of(web), optionGroups(w, login(w.david)));
    }

    @Test
    void groupCodeAndNameAreUniquePerProjectNotAcrossProjects() throws Exception {
        World w = world();
        String pa = login(w.pa);
        long web = projectGroup(pa, w, "Web Support", "WEB");
        JsonNode dupCode = call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Different", "groupCode", "web"), 409);
        assertEquals("Group code already exists in this project", dupCode.get("message").asString());
        JsonNode dupName = call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "web support", "groupCode", "DIFF"), 409);
        assertEquals("Group name already exists in this project", dupName.get("message").asString());

        long mobile = projectGroup(pa, w, "Mobile Support", "MOBILE");
        call(put("/api/projects/{p}/application-groups/{g}", w.projectId, mobile), pa,
                Map.of("groupName", "Mobile Support", "groupCode", "WEB"), 409);
        call(put("/api/projects/{p}/application-groups/{g}", w.projectId, mobile), pa,
                Map.of("groupName", "Web Support", "groupCode", "MOBILE"), 409);
        // Renaming a group to its own values is fine.
        call(put("/api/projects/{p}/application-groups/{g}", w.projectId, web), pa,
                Map.of("groupName", "Web Support", "groupCode", "WEB", "description", "same"), 200);

        // Another project may reuse the same code and name.
        World other = world();
        projectGroup(login(other.pa), other, "Web Support", "WEB");
    }

    @Test
    void creatingWithCustomerIdsIsAllOrNothingAndNeedsTheAssignmentPermission() throws Exception {
        World w = world();
        String pa = login(w.pa);
        JsonNode ok = call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Web Support", "groupCode", "WEB", "customerIds", List.of(w.abc, w.xyz)), 201);
        assertEquals(2, ok.get("customerCount").asInt());

        // An unknown, foreign-project or inactive customer rejects the whole creation: no half-created group.
        World other = world();
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Bad", "groupCode", "BAD1", "customerIds", List.of(w.abc, 987654)), 404);
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Bad", "groupCode", "BAD2", "customerIds", List.of(other.abc)), 404);
        call(patch("/api/users/{u}/status", w.sarahId), admin, Map.of("active", false), 200);
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Bad", "groupCode", "BAD3", "customerIds", List.of(w.sarahCustomer)), 409);
        assertEquals(0, call(get("/api/projects/{p}/application-groups?q=bad", w.projectId), pa, null, 200)
                .get("totalElements").asInt());
        call(post("/api/projects/{p}/application-groups", w.projectId), pa,
                Map.of("groupName", "Bad", "groupCode", "X", "customerIds", List.of(w.abc)), 400);

        // The assignment permission was granted to exactly the roles that could already edit groups.
        List<String> editors = jdbc.queryForList("select r.code from roles r join role_permissions rp on rp.role_id ="
                + " r.id join permissions p on p.id = rp.permission_id where p.code = 'APPLICATION_GROUP_UPDATE'",
                String.class);
        List<String> managers = jdbc.queryForList("select r.code from roles r join role_permissions rp on rp.role_id ="
                + " r.id join permissions p on p.id = rp.permission_id where p.code ="
                + " 'APPLICATION_GROUP_CUSTOMER_MANAGE'", String.class);
        assertEquals(new HashSet<>(editors), new HashSet<>(managers));
        assertFalse(managers.contains("BUSINESS_USER"));
        assertFalse(managers.contains("DEVELOPER"));
        assertTrue(managers.contains("PROJECT_ADMIN"));

        // A role that may create groups but not assign them cannot assign at creation either.
        String code = "GROUP_CREATE_ONLY_" + (++counter);
        long role = call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", "PROJECT"), 201)
                .get("id").asLong();
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissionCodes",
                List.of("PROJECT_VIEW", "APPLICATION_GROUP_CREATE", "APPLICATION_GROUP_VIEW")), 200);
        String name = "createonly" + counter;
        long userId = createUser(name);
        call(post("/api/projects/{p}/members", w.projectId), admin, Map.of("userId", userId, "roles", List.of(code)),
                201);
        String creator = login(name);
        call(post("/api/projects/{p}/application-groups", w.projectId), creator,
                Map.of("groupName", "Solo", "groupCode", "SOLO"), 201);
        call(post("/api/projects/{p}/application-groups", w.projectId), creator,
                Map.of("groupName", "Solo 2", "groupCode", "SOLO2", "customerIds", List.of(w.abc)), 403);
    }

    private static Set<String> usernames(JsonNode array) {
        Set<String> out = new HashSet<>();
        array.forEach(n -> out.add(n.get("username").asString()));
        return out;
    }

    private static Set<Long> idSet(JsonNode array, String field) {
        Set<Long> out = new HashSet<>();
        array.forEach(n -> out.add(n.get(field).asLong()));
        return out;
    }

    // ---- fixtures ---------------------------------------------------------------------------------------

    private World world() throws Exception {
        int n = ++counter;
        long project = call(post("/api/projects"), admin, Map.of("name", "P2 Project " + n, "code", "PT" + n,
                "timeZone", "UTC"), 201).get("id").asLong();
        String pa = "p2pa" + n;
        long paId = createUser(pa);
        addMember(project, paId, "PROJECT_ADMIN");
        long ravi = dev("p2ravi" + n, project), alex = dev("p2alex" + n, project), peter = dev("p2peter" + n, project);
        long john = biz("p2john" + n, project), mary = biz("p2mary" + n, project),
                david = biz("p2david" + n, project), sarah = biz("p2sarah" + n, project);
        String token = login(pa);
        String staffRole = "P2_STAFF_" + n;
        long staffRoleId = call(post("/api/roles"), admin, Map.of("code", staffRole, "name", staffRole,
                "scope", "PROJECT"), 201).get("id").asLong();
        call(put("/api/roles/{r}/permissions", staffRoleId), admin, Map.of("permissionCodes",
                List.of("PROJECT_VIEW", "TICKET_VIEW_ALL", "TICKET_CREATE_INCIDENT", "TICKET_CREATE_PROBLEM",
                        "TICKET_CREATE_ENHANCEMENT", "TICKET_UPDATE")), 200);
        addMember(project, createUser("p2staff" + n), staffRole);
        staff = login("p2staff" + n);
        long abc = customerOfUser(token, project, john), xyz = customerOfUser(token, project, david);
        long maryCustomer = customerOfUser(token, project, mary), sarahCustomer = customerOfUser(token, project, sarah);
        return new World(project, pa, "p2ravi" + n, "p2alex" + n, "p2peter" + n, "p2john" + n, "p2mary" + n,
                "p2david" + n, "p2sarah" + n, ravi, alex, peter, john, mary, david, sarah, abc, xyz, maryCustomer,
                sarahCustomer);
    }

    private long dev(String name, long project) throws Exception {
        long id = createUser(name);
        addMember(project, id, "DEVELOPER");
        return id;
    }

    private long biz(String name, long project) throws Exception {
        long id = createUser(name);
        addMember(project, id, "BUSINESS_USER");
        return id;
    }

    /** The id of the customer that stands for a business user, found through the customer list. */
    private long customerOfUser(String token, long project, long userId) throws Exception {
        for (JsonNode c : call(get("/api/projects/{p}/customers?size=100", project), token, null, 200)
                .get("content")) {
            if (c.get("userId").asLong() == userId) {
                return c.get("id").asLong();
            }
        }
        throw new AssertionError("no customer for user " + userId);
    }

    /** The association id between a customer and its business user (the id tickets call customerUserId). */
    private long associate(String token, World w, long customer, long userId) throws Exception {
        for (JsonNode u : call(get("/api/projects/{p}/customers/{c}/users?includeInactive=true", w.projectId,
                customer), token, null, 200)) {
            if (u.get("userId").asLong() == userId) {
                return u.get("id").asLong();
            }
        }
        throw new AssertionError("user " + userId + " is not linked to customer " + customer);
    }

    private long app(String token, World w, String code) throws Exception {
        return call(post("/api/projects/{p}/applications", w.projectId), token,
                Map.of("applicationName", "App " + code, "applicationCode", code), 201).get("id").asLong();
    }

    private long group(String token, World w, long customer, String name, String code) throws Exception {
        return call(post("/api/projects/{p}/application-groups", w.projectId), token,
                Map.of("groupName", name, "groupCode", code, "customerIds", List.of(customer)), 201).get("id")
                .asLong();
    }

    private void addApps(String token, World w, long group, long... apps) throws Exception {
        List<Long> ids = new ArrayList<>();
        for (long a : apps) {
            ids.add(a);
        }
        assertEquals(apps.length, call(post("/api/projects/{p}/application-groups/{g}/applications", w.projectId,
                group), token, Map.of("applicationIds", ids), 201).size());
    }

    private static Map<String, Object> member(long userId, String role) {
        Map<String, Object> m = new HashMap<>();
        m.put("userId", userId);
        if (role != null) {
            m.put("supportRole", role);
        }
        return m;
    }

    @SafeVarargs
    private JsonNode addSupport(String token, World w, long group, Map<String, Object>... members) throws Exception {
        return call(post("/api/projects/{p}/application-groups/{g}/support-members", w.projectId, group), token,
                Map.of("members", List.of(members)), 201);
    }

    private long memberId(String token, World w, long group, long userId) throws Exception {
        for (JsonNode m : call(get("/api/projects/{p}/application-groups/{g}/support-members", w.projectId, group),
                token, null, 200)) {
            if (m.get("userId").asLong() == userId) {
                return m.get("id").asLong();
            }
        }
        throw new AssertionError("no member " + userId);
    }

    private String roleOf(String token, World w, long group, long userId) throws Exception {
        for (JsonNode m : call(get("/api/projects/{p}/application-groups/{g}/support-members", w.projectId, group),
                token, null, 200)) {
            if (m.get("userId").asLong() == userId) {
                return m.get("supportRole").asString();
            }
        }
        throw new AssertionError("no member " + userId);
    }

    private static Set<String> codes(JsonNode assignments) {
        Set<String> out = new HashSet<>();
        assignments.forEach(a -> out.add(a.get("groupCode").asString()));
        return out;
    }

    private JsonNode incident(World w, String token, Map<String, Object> context, int expected) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("incidentDate", "2026-12-08", "summary", "Outage",
                "description", "Service down", "usersImpacted", 10, "priority", "P1"));
        if (context != null) {
            body.put("customerContext", context);
        }
        return call(post("/api/projects/{p}/incidents", w.projectId), token, body, expected);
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

    /** The HTTP status of a request, for endpoints that are expected to be gone. */
    private int statusOf(AbstractMockHttpServletRequestBuilder<?> request, String token, Object body)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        request.header("Authorization", "Bearer " + token);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private JsonNode call(AbstractMockHttpServletRequestBuilder<?> request, String token, Object body, int expected)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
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
