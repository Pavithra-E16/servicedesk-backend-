package com.sconex.ticketmanagement.appgroup;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * V15/V16 against data that already exists: a database is migrated to V14, filled the way the old model allowed
 * (several customers each owning a group called "WEB") and then migrated to the latest version. Runs on H2 in SQL
 * Server mode with the same migration files the application uses; the SQL Server variant of V16 is not exercised here.
 */
class GroupAssignmentMigrationTest {

    private static final String URL = "jdbc:h2:mem:tms_group_migration;MODE=MSSQLServer;DB_CLOSE_DELAY=-1";
    private static final String[] LOCATIONS = { "classpath:db/migration/common", "classpath:db/migration/h2" };

    private JdbcTemplate jdbc;

    private long insert(String sql, Object... args) {
        jdbc.update(sql, args);
        return jdbc.queryForObject("select max(id) from " + sql.split("\\s+")[2], Long.class);
    }

    private long user(String name) {
        return insert("insert into users (username, email, full_name, password, active, failed_logins, created_date)"
                + " values (?, ?, ?, 'x', 1, 0, current_timestamp)", name, name + "@example.com", name);
    }

    private long customer(long project, String name, String code, long by) {
        return insert("insert into business_customers (project_id, customer_name, customer_code, status, created_by,"
                + " created_date) values (?, ?, ?, 'ACTIVE', ?, current_timestamp)", project, name, code, by);
    }

    private long group(long project, long customer, String name, String code, long by) {
        return insert("insert into application_groups (project_id, customer_id, group_name, group_code, status,"
                + " created_by, created_date) values (?, ?, ?, ?, 'ACTIVE', ?, current_timestamp)", project, customer,
                name, code, by);
    }

    @Test
    void groupsOfDifferentCustomersSurviveBecomeProjectUniqueAndKeepTheirCustomerAndTickets() {
        DriverManagerDataSource ds = new DriverManagerDataSource(URL, "sa", "");
        Flyway.configure().dataSource(ds).locations(LOCATIONS).target("14").load().migrate();
        jdbc = new JdbcTemplate(ds);

        long admin = user("admin");
        long p = insert("insert into projects (name, code, status, time_zone, allow_overnight_worklogs, created_by,"
                + " created_date) values ('Mig P', 'MIGP', 'ACTIVE', 'UTC', 0, ?, current_timestamp)", admin);
        long q = insert("insert into projects (name, code, status, time_zone, allow_overnight_worklogs, created_by,"
                + " created_date) values ('Mig Q', 'MIGQ', 'ACTIVE', 'UTC', 0, ?, current_timestamp)", admin);
        long a = customer(p, "Cust A", "CA", admin), b = customer(p, "Cust B", "CB", admin),
                c = customer(p, "Cust C", "CC", admin), d = customer(q, "Cust D", "CD", admin);

        // Three customers of project P each have "WEB" / "Web Support" (one in other letter case); Q has one too.
        long g1 = group(p, a, "Web Support", "WEB", admin);
        long g2 = group(p, b, "Web Support", "WEB", admin);
        long g3 = group(p, b, "Mobile Support", "MOBILE", admin);
        long g4 = group(p, c, "WEB SUPPORT", "web", admin);
        long g5 = group(q, d, "Web Support", "WEB", admin);

        long ticket = insert("insert into tickets (ticket_number, project_id, sequence_number, ticket_type, summary,"
                + " description, status, created_by, created_date, is_deleted, version, customer_id,"
                + " application_group_id) values ('MIGP-1', ?, 1, 'INCIDENT', 's', 'd', 'NEW', ?, current_timestamp,"
                + " 0, 0, ?, ?)", p, admin, b, g2);
        long supporter = user("supporter");
        jdbc.update("insert into application_group_support_members (project_id, application_group_id, support_user_id,"
                + " support_role, status, added_by, added_date) values (?, ?, ?, 'SUPPORT_MEMBER', 'ACTIVE', ?,"
                + " current_timestamp)", p, g2, supporter, admin);

        Flyway.configure().dataSource(ds).locations(LOCATIONS).load().migrate();

        // Nothing was deleted or merged: five groups, five ACTIVE assignments, each to the customer it belonged to.
        assertEquals(5, jdbc.queryForObject("select count(*) from application_groups", Integer.class));
        List<Map<String, Object>> links = jdbc.queryForList(
                "select application_group_id g, customer_id c, status s from customer_application_groups");
        assertEquals(5, links.size());
        Map<Long, Long> customerOf = Map.of(g1, a, g2, b, g3, b, g4, c, g5, d);
        for (Map<String, Object> l : links) {
            assertEquals("ACTIVE", l.get("S"));
            assertEquals(customerOf.get(((Number) l.get("G")).longValue()), ((Number) l.get("C")).longValue());
        }

        // The first group keeps its code and name; later colliding ones are renamed from their customer.
        assertEquals("WEB", code(g1));
        assertEquals("Web Support", name(g1));
        assertEquals("WEB-" + b, code(g2));
        assertEquals("Web Support (Cust B)", name(g2));
        assertEquals("web-" + c, code(g4));
        assertEquals("WEB SUPPORT (Cust C)", name(g4));
        assertEquals("MOBILE", code(g3));
        assertEquals("Mobile Support", name(g3));
        // Every rename left an audit row with the old value; the groups that kept their values left none.
        assertEquals(4, jdbc.queryForObject("select count(*) from audit_logs where action ="
                + " 'APPLICATION_GROUP_MIGRATION_RENAMED'", Integer.class));
        assertEquals(2, jdbc.queryForObject("select count(*) from audit_logs where action ="
                + " 'APPLICATION_GROUP_MIGRATION_RENAMED' and entity_id = ?", Integer.class, g2));
        assertEquals("code WEB -> WEB-" + b, jdbc.queryForObject("select details from audit_logs where action ="
                + " 'APPLICATION_GROUP_MIGRATION_RENAMED' and entity_id = ? and details like 'code%'", String.class,
                g2));
        assertEquals(0, jdbc.queryForObject("select count(*) from audit_logs where action ="
                + " 'APPLICATION_GROUP_MIGRATION_RENAMED' and entity_id in (?, ?, ?)", Integer.class, g1, g3, g5));
        // Another project is untouched.
        assertEquals("WEB", code(g5));
        assertEquals("Web Support", name(g5));

        // The customer column is gone from the group; code and name are now unique per project.
        assertThrows(DataAccessException.class, () -> jdbc.queryForList("select customer_id from application_groups"));
        assertThrows(DataIntegrityViolationException.class, () -> group2(p, "Other Name", "WEB", admin));
        assertThrows(DataIntegrityViolationException.class, () -> group2(p, "Web Support", "NEWCODE", admin));
        assertDoesNotThrow(() -> group2(p, "Fresh Name", "FRESH", admin));

        // The ticket kept its group and customer, and the key now follows the assignment table.
        assertEquals(g2, jdbc.queryForObject("select application_group_id from tickets where id = ?", Long.class,
                ticket));
        assertEquals(b, jdbc.queryForObject("select customer_id from tickets where id = ?", Long.class, ticket));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("update tickets set customer_id = ? where id = ?", a, ticket));
        assertEquals(1, jdbc.update("update tickets set customer_id = ?, application_group_id = ? where id = ?", a, g1,
                ticket));

        // Support members stay on their group, and the new permission went to the roles that could edit groups.
        assertEquals(1, jdbc.queryForObject("select count(*) from application_group_support_members where"
                + " application_group_id = ?", Integer.class, g2));
        List<String> editors = roles("APPLICATION_GROUP_UPDATE");
        assertFalse(editors.isEmpty());
        assertEquals(editors.stream().sorted().toList(), roles("APPLICATION_GROUP_CUSTOMER_MANAGE").stream().sorted()
                .toList());
        assertFalse(roles("APPLICATION_GROUP_CUSTOMER_MANAGE").contains("BUSINESS_USER"));
        assertFalse(roles("APPLICATION_GROUP_CUSTOMER_MANAGE").contains("DEVELOPER"));
    }

    private void group2(long project, String name, String code, long by) {
        jdbc.update("insert into application_groups (project_id, group_name, group_code, status, created_by,"
                + " created_date) values (?, ?, ?, 'ACTIVE', ?, current_timestamp)", project, name, code, by);
    }

    private String code(long id) {
        return jdbc.queryForObject("select group_code from application_groups where id = ?", String.class, id);
    }

    private String name(long id) {
        return jdbc.queryForObject("select group_name from application_groups where id = ?", String.class, id);
    }

    private List<String> roles(String permission) {
        return jdbc.queryForList("select r.code from roles r join role_permissions rp on rp.role_id = r.id"
                + " join permissions p on p.id = rp.permission_id where p.code = ?", String.class, permission);
    }
}
