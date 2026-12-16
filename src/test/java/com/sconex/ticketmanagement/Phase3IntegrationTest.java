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

/** Phase 3: the permission matrix and its effect on real requests. H2 in SQL Server mode; TEST_DB_* for SQL Server. */
@SpringBootTest(properties = {
        "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:tms_phase3;MODE=MSSQLServer;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=30000}",
        "spring.datasource.username=${TEST_DB_USERNAME:sa}",
        "spring.datasource.password=${TEST_DB_PASSWORD:}",
        "spring.datasource.driver-class-name=${TEST_DB_DRIVER:org.h2.Driver}",
        "app.security.jwt-secret=test-secret-test-secret-test-secret-1234",
        "app.bootstrap.admin-username=superadmin",
        "app.bootstrap.admin-password=Passw0rd!",
        "app.scheduler.enabled=false",
        "app.attachments.storage-dir=target/test-attachments-p3" })
@AutoConfigureMockMvc
class Phase3IntegrationTest {

    private static final String PASSWORD = "Passw0rd!";
    private static int counter;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = login("superadmin");
    }

    @Test
    void everyExistingPermissionIsMappedToAModuleAndAction() throws Exception {
        long business = roleId("BUSINESS_USER");
        JsonNode m = call(get("/api/permissions/matrix").param("roleId", "" + business), admin, null, 200);
        assertEquals("BUSINESS_USER", m.get("roleCode").asString());
        Map<String, JsonNode> modules = new LinkedHashMap<>();
        m.get("modules").forEach(x -> modules.put(x.get("moduleCode").asString(), x));
        assertFalse(modules.containsKey("OTHER"), "every shipped permission must belong to a module");
        // 41 shipped permissions in Phase 1 and 2, nothing lost, nothing duplicated.
        Set<String> codes = new TreeSet<>();
        modules.values().forEach(x -> {
            x.get("permissions").forEach(p -> assertTrue(codes.add(p.get("permissionCode").asString())));
            x.get("advancedPermissions").forEach(p -> assertTrue(codes.add(p.get("permissionCode").asString())));
        });
        assertEquals(allPermissionCodes(), codes);

        // Dashboard has View only; Support Teams has Add, Edit, Delete and View, in column order.
        assertEquals(List.of("DASHBOARD_VIEW"), codesOf(modules.get("DASHBOARD").get("permissions")));
        assertEquals(List.of("APPLICATION_GROUP_SUPPORT_ADD", "APPLICATION_GROUP_SUPPORT_UPDATE",
                "APPLICATION_GROUP_SUPPORT_REMOVE", "APPLICATION_GROUP_SUPPORT_VIEW"),
                codesOf(modules.get("SUPPORT_TEAMS").get("permissions")));
        // Workflow permissions are advanced and are never forced into CRUD columns.
        assertTrue(codesOf(modules.get("TICKETS").get("advancedPermissions"))
                .containsAll(List.of("TICKET_VIEW_ALL", "TICKET_VIEW_OWN", "TICKET_RESOLVE")));
        assertEquals(List.of("TICKET_CREATE_INCIDENT"), codesOf(modules.get("INCIDENTS").get("advancedPermissions")));
        assertTrue(modules.get("DASHBOARD").get("advancedPermissions").isEmpty());
        // The seeded BUSINESS_USER role: customers are view-only, so the module is partly selected.
        assertEquals("SOME", modules.get("CUSTOMERS").get("selectionState").asString());
        assertTrue(assigned(modules.get("CUSTOMERS"), "CUSTOMER_VIEW"));
        assertFalse(assigned(modules.get("CUSTOMERS"), "CUSTOMER_UPDATE"));
        assertEquals("NONE", modules.get("USERS").get("selectionState").asString());
        assertTrue(m.get("editable").asBoolean());
    }

    @Test
    void savingAndReopeningReturnsTheExactSelection() throws Exception {
        long role = createRole("PROJECT");
        // Whole module selected -> ALL; partial -> SOME; special permissions stay independent.
        JsonNode saved = save(role, null, "CUSTOMER_VIEW", "APPLICATION_UPDATE", "CUSTOMER_UPDATE",
                "APPLICATION_VIEW", "TICKET_VIEW_OWN");
        assertEquals("ALL", state(saved, "CUSTOMERS"));
        assertEquals("SOME", state(saved, "TICKETS"));
        assertEquals("NONE", state(saved, "APPLICATION_GROUPS"));
        assertEquals(5, saved.get("assignedCount").asInt());
        assertEquals(Set.of("CUSTOMER_VIEW", "APPLICATION_UPDATE", "CUSTOMER_UPDATE", "APPLICATION_VIEW",
                "TICKET_VIEW_OWN"), assignedCodes(call(get("/api/permissions/matrix").param("roleId", "" + role),
                        admin, null, 200)));
        // View alone did not bring View All, nor did Add bring anything else.
        assertFalse(assignedCodes(saved).contains("TICKET_VIEW_ALL"));

        // Deselecting is saving a smaller set; a duplicated code is collapsed, not rejected.
        JsonNode smaller = save(role, null, "CUSTOMER_VIEW", "CUSTOMER_VIEW");
        assertEquals(Set.of("CUSTOMER_VIEW"), assignedCodes(smaller));
        assertEquals(1, jdbc.queryForObject("select count(*) from role_permissions where role_id = ?",
                Integer.class, role));

        // An empty selection clears the role. The original endpoint still works with its old field name.
        call(put("/api/roles/{r}/permissions", role), admin, Map.of("permissions", List.of("APPLICATION_VIEW")), 200);
        assertEquals(Set.of("APPLICATION_VIEW"), assignedCodes(call(get("/api/permissions/matrix")
                .param("roleId", "" + role), admin, null, 200)));
        assertEquals(List.of("APPLICATION_VIEW"), asList(call(get("/api/roles/{r}/permissions", role), admin, null, 200)));
        assertEquals(0, assignedCodes(save(role, null)).size());
    }

    @Test
    void invalidRequestsAreRejectedAndChangeNothing() throws Exception {
        long role = createRole("PROJECT");
        save(role, null, "CUSTOMER_VIEW");
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", role,
                "permissionCodes", List.of("APPLICATION_VIEW", "NOT_A_PERMISSION")), 400);
        assertEquals(Set.of("CUSTOMER_VIEW"), assignedCodes(call(get("/api/permissions/matrix")
                .param("roleId", "" + role), admin, null, 200)));
        // A project role cannot hold a global permission; nothing is applied.
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", role,
                "permissionCodes", List.of("APPLICATION_VIEW", "USER_MANAGE")), 400);
        assertEquals(Set.of("CUSTOMER_VIEW"), assignedCodes(call(get("/api/permissions/matrix")
                .param("roleId", "" + role), admin, null, 200)));
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", role), 400);
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", 999999, "permissionCodes", List.of()), 404);
        call(put("/api/roles/{r}/permissions", role), admin, Map.of(), 400);
        // Global permissions are not selectable on a project role in the matrix.
        JsonNode m = call(get("/api/permissions/matrix").param("roleId", "" + role), admin, null, 200);
        assertFalse(selectable(m, "USER_MANAGE"));
        assertTrue(selectable(m, "CUSTOMER_VIEW"));
    }

    @Test
    void protectedAndUnauthorizedRolesCannotBeChanged() throws Exception {
        long superAdmin = roleId("SUPER_ADMIN");
        JsonNode m = call(get("/api/permissions/matrix").param("roleId", "" + superAdmin), admin, null, 200);
        assertFalse(m.get("editable").asBoolean());
        assertFalse(selectable(m, "CUSTOMER_VIEW"));
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", superAdmin,
                "permissionCodes", List.of("PROJECT_VIEW")), 403);
        call(put("/api/roles/{r}/permissions", superAdmin), admin, Map.of("permissions", List.of("PROJECT_VIEW")), 403);

        // Project administrators, developers and business users cannot manage roles at all.
        long project = project();
        String pa = member(project, "PROJECT_ADMIN"), dev = member(project, "DEVELOPER");
        long business = roleId("BUSINESS_USER");
        for (String token : List.of(pa, dev)) {
            call(get("/api/permissions/matrix").param("roleId", "" + business), token, null, 403);
            call(put("/api/permissions/matrix"), token, Map.of("roleId", business,
                    "permissionCodes", List.of("PROJECT_VIEW", "TICKET_VIEW_ALL")), 403);
            call(put("/api/roles/{r}/permissions", superAdmin), token, Map.of("permissions", List.of()), 403);
        }
        call(get("/api/permissions/matrix").param("roleId", "" + business), null, null, 401);
        call(put("/api/permissions/matrix"), null, Map.of("roleId", business, "permissionCodes", List.of()), 401);
    }

    @Test
    void aRoleManagerCannotGrantGlobalPermissionsTheyDoNotHold() throws Exception {
        // A global role with ROLE_MANAGE but not USER_MANAGE.
        long manager = createRole("GLOBAL");
        save(manager, null, "ROLE_MANAGE", "PROJECT_VIEW");
        long managerUser = createUser("p3mgr" + (++counter));
        call(put("/api/users/{u}/global-roles", managerUser), admin,
                Map.of("roles", List.of(codeOf(manager))), 200);
        String token = login(usernameOf(managerUser));

        long target = createRole("GLOBAL");
        call(put("/api/permissions/matrix"), token, Map.of("roleId", target,
                "permissionCodes", List.of("USER_MANAGE")), 403);
        assertEquals(0, assignedCodes(call(get("/api/permissions/matrix").param("roleId", "" + target),
                admin, null, 200)).size());
        // What they do hold, they may hand out.
        call(put("/api/permissions/matrix"), token, Map.of("roleId", target,
                "permissionCodes", List.of("ROLE_MANAGE", "CUSTOMER_VIEW")), 200);
        // The role manager still cannot touch the protected SUPER_ADMIN role.
        call(put("/api/permissions/matrix"), token, Map.of("roleId", roleId("SUPER_ADMIN"),
                "permissionCodes", List.of("PROJECT_VIEW")), 403);
    }

    @Test
    void projectContextIsValidated() throws Exception {
        long role = createRole("PROJECT");
        long other = project();
        JsonNode m = call(get("/api/permissions/matrix").param("roleId", "" + role).param("projectId", "" + other),
                admin, null, 200);
        assertEquals(other, m.get("projectId").asLong());
        assertTrue(m.get("affectsAllProjects").asBoolean(), "roles are shared by every project that uses them");
        assertEquals(0, m.get("projectMemberCount").asLong());
        long business = roleId("BUSINESS_USER");
        String bizToken = member(other, "BUSINESS_USER");
        assertTrue(call(get("/api/permissions/matrix").param("roleId", "" + business).param("projectId", "" + other),
                admin, null, 200).get("projectMemberCount").asLong() >= 1);
        assertNotNull(bizToken);
        // Unknown project, and a global role with a project id, are refused.
        call(get("/api/permissions/matrix").param("roleId", "" + role).param("projectId", "999999"), admin, null, 404);
        long global = createRole("GLOBAL");
        call(get("/api/permissions/matrix").param("roleId", "" + global).param("projectId", "" + other),
                admin, null, 400);
        call(put("/api/permissions/matrix"), admin, Map.of("roleId", global, "projectId", other,
                "permissionCodes", List.of("CUSTOMER_VIEW")), 400);
    }

    @Test
    void changesTakeEffectOnTheNextRequestWithTheSameToken() throws Exception {
        long project = project();
        long role = createRole("PROJECT");
        save(role, project, "PROJECT_VIEW", "CUSTOMER_VIEW");
        long user = createUser("p3user" + (++counter));
        call(post("/api/projects/{p}/members", project), admin,
                Map.of("userId", user, "roles", List.of(codeOf(role))), 201);
        String token = login(usernameOf(user));

        call(get("/api/projects/{p}/customers", project), token, null, 200);
        assertTrue(effective(token, project).contains("CUSTOMER_VIEW"));
        call(get("/api/projects/{p}/applications", project), token, null, 403);

        // Remove customers, add applications: the same JWT sees the change immediately.
        save(role, project, "PROJECT_VIEW", "APPLICATION_VIEW");
        call(get("/api/projects/{p}/customers", project), token, null, 403);
        call(get("/api/projects/{p}/applications", project), token, null, 200);
        assertFalse(effective(token, project).contains("CUSTOMER_VIEW"));
        assertTrue(effective(token, project).contains("APPLICATION_VIEW"));
        // Another project's members of the same role would be affected too; a different role is not.
        long project2 = project();
        String dev2 = member(project2, "DEVELOPER");
        call(get("/api/projects/{p}/customers", project2), dev2, null, 200);
    }

    @Test
    void changesAreAuditedWithAddedAndRemovedPermissions() throws Exception {
        long project = project();
        long role = createRole("PROJECT");
        save(role, project, "CUSTOMER_VIEW", "APPLICATION_CREATE");
        save(role, project, "CUSTOMER_VIEW", "APPLICATION_VIEW");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select details, project_id, actor_id from audit_logs where action = 'ROLE_PERMISSIONS_CHANGED' "
                        + "and entity_id = ? order by id", role);
        assertEquals(2, rows.size());
        String second = (String) rows.get(1).get("details");
        assertTrue(second.contains("added=[APPLICATION_VIEW]"), second);
        assertTrue(second.contains("removed=[APPLICATION_CREATE]"), second);
        assertTrue(second.contains("role=" + codeOf(role)), second);
        assertEquals(project, ((Number) rows.get(1).get("project_id")).longValue());
        assertNotNull(rows.get(1).get("actor_id"));
        assertFalse(second.toLowerCase().contains("password"));
    }

    // ------------------------------------------------------------------------------------------------

    private JsonNode save(long role, Long project, String... codes) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("roleId", role);
        if (project != null) {
            body.put("projectId", project);
        }
        body.put("permissionCodes", List.of(codes));
        return call(put("/api/permissions/matrix"), admin, body, 200);
    }

    private long createRole(String scope) throws Exception {
        String code = "P3ROLE" + (++counter) + "X";
        return call(post("/api/roles"), admin, Map.of("code", code, "name", code, "scope", scope), 201)
                .get("id").asLong();
    }

    private long roleId(String code) throws Exception {
        for (JsonNode r : call(get("/api/roles"), admin, null, 200)) {
            if (code.equals(r.get("code").asString())) {
                return r.get("id").asLong();
            }
        }
        throw new AssertionError("no role " + code);
    }

    private String codeOf(long roleId) {
        return jdbc.queryForObject("select code from roles where id = ?", String.class, roleId);
    }

    private String usernameOf(long userId) {
        return jdbc.queryForObject("select username from users where id = ?", String.class, userId);
    }

    private Set<String> allPermissionCodes() {
        return new TreeSet<>(jdbc.queryForList("select code from permissions where is_active = 1", String.class));
    }

    private long project() throws Exception {
        int n = ++counter;
        return call(post("/api/projects"), admin, Map.of("name", "P3 Project " + n, "code", "P3" + n,
                "timeZone", "UTC"), 201).get("id").asLong();
    }

    private String member(long project, String role) throws Exception {
        String name = "p3m" + (++counter);
        long id = createUser(name);
        call(post("/api/projects/{p}/members", project), admin, Map.of("userId", id, "roles", List.of(role)), 201);
        return login(name);
    }

    private long createUser(String name) throws Exception {
        return call(post("/api/users"), admin, Map.of("email", name + "@example.com",
                "fullName", name, "password", PASSWORD), 201).get("id").asLong();
    }

    private Set<String> effective(String token, long project) throws Exception {
        for (JsonNode p : call(get("/api/auth/me"), token, null, 200).get("projects")) {
            if (p.get("projectId").asLong() == project) {
                return new TreeSet<>(asList(p.get("permissions")));
            }
        }
        return Set.of();
    }

    private static List<String> asList(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asString()));
        return out;
    }

    private static List<String> codesOf(JsonNode permissions) {
        List<String> out = new ArrayList<>();
        permissions.forEach(p -> out.add(p.get("permissionCode").asString()));
        return out;
    }

    private static boolean assigned(JsonNode module, String code) {
        for (String key : List.of("permissions", "advancedPermissions")) {
            for (JsonNode p : module.get(key)) {
                if (code.equals(p.get("permissionCode").asString())) {
                    return p.get("assigned").asBoolean();
                }
            }
        }
        throw new AssertionError(code);
    }

    private static boolean selectable(JsonNode matrix, String code) {
        for (JsonNode m : matrix.get("modules")) {
            for (String key : List.of("permissions", "advancedPermissions")) {
                for (JsonNode p : m.get(key)) {
                    if (code.equals(p.get("permissionCode").asString())) {
                        return p.get("selectable").asBoolean();
                    }
                }
            }
        }
        throw new AssertionError(code);
    }

    private static String state(JsonNode matrix, String module) {
        for (JsonNode m : matrix.get("modules")) {
            if (module.equals(m.get("moduleCode").asString())) {
                return m.get("selectionState").asString();
            }
        }
        throw new AssertionError(module);
    }

    private static Set<String> assignedCodes(JsonNode matrix) {
        Set<String> out = new TreeSet<>();
        for (JsonNode m : matrix.get("modules")) {
            for (String key : List.of("permissions", "advancedPermissions")) {
                for (JsonNode p : m.get(key)) {
                    if (p.get("assigned").asBoolean()) {
                        out.add(p.get("permissionCode").asString());
                    }
                }
            }
        }
        return out;
    }

    /** Users created through the API sign in with their email; the bootstrap admin keeps its username. */
    private static String loginName(String name) {
        return name.equals("superadmin") || name.contains("@") ? name : name + "@example.com";
    }

    private String login(String username) throws Exception {
        return call(post("/api/auth/login"), null, Map.of("username", loginName(username), "password", PASSWORD), 200)
                .get("accessToken").asString();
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
