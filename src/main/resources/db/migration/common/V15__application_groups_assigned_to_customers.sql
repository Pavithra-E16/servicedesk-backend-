-- Application groups become project level and are ASSIGNED to business users (customers).
-- This migration is purely additive and portable (SQL Server and H2): it adds the assignment table, back-fills it,
-- makes group code and name unique per project and registers the new permission. The structural swap on the
-- tickets and application_groups tables (V16) is vendor specific because it has to look up real constraint names.

-- 1. One row per (group, customer). Re-assigning reactivates the row, so the plain UNIQUE is enough.
CREATE TABLE customer_application_groups (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    application_group_id BIGINT NOT NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_cag_group_customer UNIQUE (application_group_id, customer_id),
    CONSTRAINT fk_cag_customer FOREIGN KEY (customer_id, project_id) REFERENCES business_customers(id, project_id),
    CONSTRAINT fk_cag_group FOREIGN KEY (application_group_id, project_id) REFERENCES application_groups(id, project_id),
    CONSTRAINT ck_cag_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_cag_customer ON customer_application_groups(project_id, customer_id, status);
CREATE INDEX ix_cag_group ON customer_application_groups(application_group_id, status);

-- 2. Back-fill: every existing group stays assigned to the customer it belonged to.
INSERT INTO customer_application_groups (project_id, customer_id, application_group_id, status, created_by, created_date)
SELECT project_id, customer_id, id, 'ACTIVE', created_by, created_date FROM application_groups;

-- 3. Code and name were unique per customer, so two customers could both own "WEB". They become unique per
--    project: the group with the lowest id keeps its code and name, every later one is renamed deterministically
--    from its customer. Nothing is deleted or merged and every group keeps the link created above.
--    "WEB" -> "WEB-<customerId>" (cut to fit 30 characters); "Web Support" -> "Web Support (<customerName>)".
--    Each rename is written to audit_logs first (inserts are allowed; only UPDATE and DELETE are blocked there), so
--    the old value can always be found again: action APPLICATION_GROUP_MIGRATION_RENAMED, entity_id = group id.
INSERT INTO audit_logs (action, entity_type, entity_id, project_id, actor_id, details, created_date)
SELECT 'APPLICATION_GROUP_MIGRATION_RENAMED', 'APPLICATION_GROUP', id, project_id, NULL,
       CONCAT('code ', group_code, ' -> ', LEFT(group_code, 29 - LEN(CAST(customer_id AS NVARCHAR(20)))), '-',
              CAST(customer_id AS NVARCHAR(20))),
       CURRENT_TIMESTAMP
FROM application_groups
WHERE EXISTS (SELECT 1 FROM application_groups o
               WHERE o.project_id = application_groups.project_id AND o.id < application_groups.id
                 AND UPPER(o.group_code) = UPPER(application_groups.group_code));

INSERT INTO audit_logs (action, entity_type, entity_id, project_id, actor_id, details, created_date)
SELECT 'APPLICATION_GROUP_MIGRATION_RENAMED', 'APPLICATION_GROUP', id, project_id, NULL,
       CONCAT('name ', group_name, ' -> ', LEFT(group_name, 75), ' (',
              LEFT((SELECT c.customer_name FROM business_customers c WHERE c.id = application_groups.customer_id), 70),
              ')'),
       CURRENT_TIMESTAMP
FROM application_groups
WHERE EXISTS (SELECT 1 FROM application_groups o
               WHERE o.project_id = application_groups.project_id AND o.id < application_groups.id
                 AND UPPER(o.group_name) = UPPER(application_groups.group_name));

UPDATE application_groups
SET group_code = CONCAT(LEFT(group_code, 29 - LEN(CAST(customer_id AS NVARCHAR(20)))), '-', CAST(customer_id AS NVARCHAR(20)))
WHERE EXISTS (SELECT 1 FROM application_groups o
               WHERE o.project_id = application_groups.project_id AND o.id < application_groups.id
                 AND UPPER(o.group_code) = UPPER(application_groups.group_code));

UPDATE application_groups
SET group_name = CONCAT(LEFT(group_name, 75), ' (',
        LEFT((SELECT c.customer_name FROM business_customers c WHERE c.id = application_groups.customer_id), 70), ')')
WHERE EXISTS (SELECT 1 FROM application_groups o
               WHERE o.project_id = application_groups.project_id AND o.id < application_groups.id
                 AND UPPER(o.group_name) = UPPER(application_groups.group_name));

ALTER TABLE application_groups ADD CONSTRAINT uq_ag_project_code UNIQUE (project_id, group_code);
ALTER TABLE application_groups ADD CONSTRAINT uq_ag_project_name UNIQUE (project_id, group_name);

-- 4. Permission to assign and unassign business users. Granted to every role that may already edit groups,
--    exactly like the other application group permissions (V8): business-user and support roles only get it if
--    they had APPLICATION_GROUP_UPDATE.
INSERT INTO permissions (code, description, scope, module_code, module_name, module_group, module_order,
                         permission_name, action_type, display_order)
VALUES ('APPLICATION_GROUP_CUSTOMER_MANAGE', 'APPLICATION_GROUP_CUSTOMER_MANAGE', 'PROJECT', 'GROUP_USERS',
        'Group Users', 'Customer Management', 245, 'Assign business users to a group', 'SPECIAL', 1);

INSERT INTO role_permissions (role_id, permission_id)
SELECT rp.role_id, np.id
FROM role_permissions rp
JOIN permissions op ON op.id = rp.permission_id AND op.code = 'APPLICATION_GROUP_UPDATE'
CROSS JOIN permissions np
WHERE np.code = 'APPLICATION_GROUP_CUSTOMER_MANAGE';
