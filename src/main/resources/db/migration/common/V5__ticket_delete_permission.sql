INSERT INTO permissions (code, description, scope) VALUES ('TICKET_DELETE', 'TICKET_DELETE', 'PROJECT');
INSERT INTO role_permissions (role_id, permission_id) SELECT r.id, p.id FROM roles r CROSS JOIN permissions p WHERE r.code IN ('SUPER_ADMIN', 'PROJECT_ADMIN') AND p.code = 'TICKET_DELETE';
