-- Manual rollback of V6 (run by hand, then DELETE the version 6 row from flyway_schema_history).
DELETE FROM role_permissions
WHERE role_id = (SELECT id FROM roles WHERE code = 'BUSINESS_USER')
  AND permission_id = (SELECT id FROM permissions WHERE code = 'TICKET_UPDATE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'DEVELOPER' AND p.code = 'TICKET_UPDATE'
  AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id AND rp.permission_id = p.id);
