-- Phase 2: Project -> Customer -> Customer users -> Application groups -> Applications -> Support team.
-- Every table carries project_id; composite foreign keys (id, project_id) stop rows crossing projects.
-- Nothing is cascade-deleted. Associations are deactivated (status = 'INACTIVE') and reactivated in place,
-- so one row exists per pair and the plain UNIQUE constraints prevent duplicate active associations.

CREATE TABLE business_customers (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    customer_name NVARCHAR(150) NOT NULL,
    customer_code NVARCHAR(30) NOT NULL,
    description NVARCHAR(1000) NULL,
    contact_email NVARCHAR(200) NULL,
    contact_phone NVARCHAR(40) NULL,
    address NVARCHAR(500) NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_bc_id_project UNIQUE (id, project_id),
    CONSTRAINT uq_bc_project_code UNIQUE (project_id, customer_code),
    CONSTRAINT uq_bc_project_name UNIQUE (project_id, customer_name),
    CONSTRAINT fk_bc_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT fk_bc_created_by FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT ck_bc_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_bc_project_status ON business_customers(project_id, status);

CREATE TABLE business_customer_users (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    customer_user_type NVARCHAR(30) NULL,
    is_primary BIT NOT NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_bcu_id_project UNIQUE (id, project_id),
    CONSTRAINT uq_bcu_customer_user UNIQUE (customer_id, user_id),
    CONSTRAINT fk_bcu_customer FOREIGN KEY (customer_id, project_id) REFERENCES business_customers(id, project_id),
    CONSTRAINT fk_bcu_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT ck_bcu_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_bcu_user ON business_customer_users(user_id, status);
CREATE INDEX ix_bcu_customer ON business_customer_users(project_id, customer_id, status);

CREATE TABLE applications (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    application_name NVARCHAR(150) NOT NULL,
    application_code NVARCHAR(30) NOT NULL,
    description NVARCHAR(1000) NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_app_id_project UNIQUE (id, project_id),
    CONSTRAINT uq_app_project_code UNIQUE (project_id, application_code),
    CONSTRAINT fk_app_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT ck_app_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_app_project_status ON applications(project_id, status);

CREATE TABLE application_groups (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    group_name NVARCHAR(150) NOT NULL,
    group_code NVARCHAR(30) NOT NULL,
    description NVARCHAR(1000) NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_ag_id_project UNIQUE (id, project_id),
    CONSTRAINT uq_ag_id_customer UNIQUE (id, customer_id),
    CONSTRAINT uq_ag_customer_code UNIQUE (customer_id, group_code),
    CONSTRAINT uq_ag_customer_name UNIQUE (customer_id, group_name),
    CONSTRAINT fk_ag_customer FOREIGN KEY (customer_id, project_id) REFERENCES business_customers(id, project_id),
    CONSTRAINT ck_ag_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_ag_customer ON application_groups(project_id, customer_id, status);

CREATE TABLE application_group_applications (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    application_group_id BIGINT NOT NULL,
    application_id BIGINT NOT NULL,
    status NVARCHAR(10) NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_aga_group_app UNIQUE (application_group_id, application_id),
    CONSTRAINT fk_aga_group FOREIGN KEY (application_group_id, project_id) REFERENCES application_groups(id, project_id),
    CONSTRAINT fk_aga_app FOREIGN KEY (application_id, project_id) REFERENCES applications(id, project_id),
    CONSTRAINT ck_aga_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_aga_app ON application_group_applications(application_id, status);

CREATE TABLE application_group_support_members (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    application_group_id BIGINT NOT NULL,
    support_user_id BIGINT NOT NULL,
    support_role NVARCHAR(20) NOT NULL,
    status NVARCHAR(10) NOT NULL,
    added_by BIGINT NOT NULL,
    added_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_agsm_group_user UNIQUE (application_group_id, support_user_id),
    CONSTRAINT fk_agsm_group FOREIGN KEY (application_group_id, project_id) REFERENCES application_groups(id, project_id),
    CONSTRAINT fk_agsm_user FOREIGN KEY (support_user_id) REFERENCES users(id),
    CONSTRAINT ck_agsm_status CHECK (status IN ('ACTIVE','INACTIVE')),
    CONSTRAINT ck_agsm_role CHECK (support_role IN ('SUPPORT_LEAD','SUPPORT_MEMBER'))
);
CREATE INDEX ix_agsm_user ON application_group_support_members(support_user_id, status);
CREATE INDEX ix_agsm_group ON application_group_support_members(project_id, application_group_id, status);

-- Optional customer/application classification of a ticket. All columns are nullable, so existing tickets
-- and existing ticket creation keep working unchanged.
ALTER TABLE tickets ADD customer_id BIGINT NULL;
ALTER TABLE tickets ADD application_group_id BIGINT NULL;
ALTER TABLE tickets ADD application_id BIGINT NULL;
ALTER TABLE tickets ADD customer_user_id BIGINT NULL;
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_customer FOREIGN KEY (customer_id, project_id)
    REFERENCES business_customers(id, project_id);
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_group_project FOREIGN KEY (application_group_id, project_id)
    REFERENCES application_groups(id, project_id);
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_group_customer FOREIGN KEY (application_group_id, customer_id)
    REFERENCES application_groups(id, customer_id);
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_application FOREIGN KEY (application_id, project_id)
    REFERENCES applications(id, project_id);
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_customer_user FOREIGN KEY (customer_user_id, project_id)
    REFERENCES business_customer_users(id, project_id);
CREATE INDEX ix_tickets_customer ON tickets(project_id, customer_id);
CREATE INDEX ix_tickets_group ON tickets(project_id, application_group_id);
