-- A PROJECT-scope role must not hold GLOBAL permissions (V8 granted PROJECT_ADMIN everything, global ones included).
-- GLOBAL roles such as SUPER_ADMIN are not touched. Idempotent: re-running deletes nothing.
DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE scope = 'PROJECT')
  AND permission_id IN (SELECT id FROM permissions WHERE scope = 'GLOBAL');
