-- Developers see only the tickets of the application groups they support (plus tickets they created or are
-- assigned to) instead of every ticket of the project. SUPER_ADMIN and PROJECT_ADMIN keep TICKET_VIEW_ALL.
INSERT INTO permissions (code, description, scope, module_code, module_name, module_group, module_order,
                         permission_name, action_type, display_order)
VALUES ('TICKET_VIEW_GROUP', 'TICKET_VIEW_GROUP', 'PROJECT', 'TICKETS', 'Tickets', 'Ticket Management', 100,
        'View tickets of my support groups', 'SPECIAL', 4);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.code = 'DEVELOPER' AND p.code = 'TICKET_VIEW_GROUP';

DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE code = 'DEVELOPER')
  AND permission_id IN (SELECT id FROM permissions WHERE code = 'TICKET_VIEW_ALL');
