-- Ticket edit: grant TICKET_UPDATE to BUSINESS_USER, take it away from DEVELOPER.
-- Reuses the existing TICKET_UPDATE permission; SUPER_ADMIN and PROJECT_ADMIN are not touched.
-- Idempotent. Rollback script: db/rollback/V6__rollback.sql (not scanned by Flyway).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'BUSINESS_USER' AND p.code = 'TICKET_UPDATE'
  AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id AND rp.permission_id = p.id);

DELETE FROM role_permissions
WHERE role_id = (SELECT id FROM roles WHERE code = 'DEVELOPER')
  AND permission_id = (SELECT id FROM permissions WHERE code = 'TICKET_UPDATE');
