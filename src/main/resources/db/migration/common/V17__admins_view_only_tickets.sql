-- SUPER_ADMIN and PROJECT_ADMIN may only view tickets: remove the create and edit permissions from them.
-- Only the two built-in admin roles are touched. BUSINESS_USER, DEVELOPER and custom roles keep what they have,
-- and the permissions themselves stay (BUSINESS_USER still uses them). Idempotent: re-running deletes nothing.
DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE code IN ('SUPER_ADMIN', 'PROJECT_ADMIN'))
  AND permission_id IN (SELECT id FROM permissions
                        WHERE code IN ('TICKET_CREATE_INCIDENT', 'TICKET_CREATE_PROBLEM',
                                       'TICKET_CREATE_ENHANCEMENT', 'TICKET_UPDATE'));
