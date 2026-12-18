-- Reverts V18 for PROJECT_ADMIN: the frontend builds its Projects / Roles / Dashboard / Audit menus from the
-- permission codes of the user's project role (/api/auth/me), so those global codes must stay on PROJECT_ADMIN.
-- Only the global permissions are put back; the ticket create/edit exclusions of V17 are not affected.
-- Idempotent: rows that already exist are skipped (a database that never applied V18 is unchanged).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'PROJECT_ADMIN' AND p.scope = 'GLOBAL'
  AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id AND rp.permission_id = p.id);
