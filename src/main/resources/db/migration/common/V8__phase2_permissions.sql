-- Phase 2 permissions (all project-scoped) and their default role grants. Roles remain data:
-- adjust with PUT /api/roles/{id}/permissions.
INSERT INTO permissions (code, description, scope) VALUES ('CUSTOMER_VIEW', 'CUSTOMER_VIEW', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('CUSTOMER_CREATE', 'CUSTOMER_CREATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('CUSTOMER_UPDATE', 'CUSTOMER_UPDATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('CUSTOMER_USER_MANAGE', 'CUSTOMER_USER_MANAGE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_VIEW', 'APPLICATION_VIEW', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_CREATE', 'APPLICATION_CREATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_UPDATE', 'APPLICATION_UPDATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_VIEW', 'APPLICATION_GROUP_VIEW', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_CREATE', 'APPLICATION_GROUP_CREATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_UPDATE', 'APPLICATION_GROUP_UPDATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_APPLICATION_MANAGE', 'APPLICATION_GROUP_APPLICATION_MANAGE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_SUPPORT_VIEW', 'APPLICATION_GROUP_SUPPORT_VIEW', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_SUPPORT_ADD', 'APPLICATION_GROUP_SUPPORT_ADD', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_SUPPORT_UPDATE', 'APPLICATION_GROUP_SUPPORT_UPDATE', 'PROJECT');
INSERT INTO permissions (code, description, scope) VALUES ('APPLICATION_GROUP_SUPPORT_REMOVE', 'APPLICATION_GROUP_SUPPORT_REMOVE', 'PROJECT');

-- SUPER_ADMIN and PROJECT_ADMIN: everything.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code IN ('SUPER_ADMIN', 'PROJECT_ADMIN')
  AND p.code IN ('CUSTOMER_VIEW','CUSTOMER_CREATE','CUSTOMER_UPDATE','CUSTOMER_USER_MANAGE',
                 'APPLICATION_VIEW','APPLICATION_CREATE','APPLICATION_UPDATE',
                 'APPLICATION_GROUP_VIEW','APPLICATION_GROUP_CREATE','APPLICATION_GROUP_UPDATE',
                 'APPLICATION_GROUP_APPLICATION_MANAGE','APPLICATION_GROUP_SUPPORT_VIEW',
                 'APPLICATION_GROUP_SUPPORT_ADD','APPLICATION_GROUP_SUPPORT_UPDATE','APPLICATION_GROUP_SUPPORT_REMOVE');

-- BUSINESS_USER: read-only, and only for customers they are associated with (enforced in code).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'BUSINESS_USER' AND p.code IN ('CUSTOMER_VIEW','APPLICATION_VIEW','APPLICATION_GROUP_VIEW');

-- DEVELOPER: read-only, including support teams and their own group assignments.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'DEVELOPER' AND p.code IN ('CUSTOMER_VIEW','APPLICATION_VIEW','APPLICATION_GROUP_VIEW','APPLICATION_GROUP_SUPPORT_VIEW');
