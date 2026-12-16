CREATE TABLE users (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    username NVARCHAR(60) NOT NULL,
    email NVARCHAR(200) NOT NULL,
    full_name NVARCHAR(150) NOT NULL,
    password_hash NVARCHAR(100) NOT NULL,
    active BIT NOT NULL,
    failed_logins INT NOT NULL,
    locked_until DATETIME2 NULL,
    created_by BIGINT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_users_username UNIQUE (username),
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE projects (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    name NVARCHAR(150) NOT NULL,
    code NVARCHAR(20) NOT NULL,
    description NVARCHAR(1000) NULL,
    status NVARCHAR(20) NOT NULL,
    time_zone NVARCHAR(60) NOT NULL,
    allow_overnight_worklogs BIT NOT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    CONSTRAINT uq_projects_name UNIQUE (name),
    CONSTRAINT uq_projects_code UNIQUE (code),
    CONSTRAINT ck_projects_status CHECK (status IN ('ACTIVE','INACTIVE'))
);

CREATE TABLE roles (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    code NVARCHAR(50) NOT NULL,
    name NVARCHAR(100) NOT NULL,
    description NVARCHAR(500) NULL,
    scope NVARCHAR(10) NOT NULL,
    system_role BIT NOT NULL,
    CONSTRAINT uq_roles_code UNIQUE (code),
    CONSTRAINT ck_roles_scope CHECK (scope IN ('GLOBAL','PROJECT'))
);

CREATE TABLE permissions (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    code NVARCHAR(60) NOT NULL,
    description NVARCHAR(300) NOT NULL,
    scope NVARCHAR(10) NOT NULL,
    CONSTRAINT uq_permissions_code UNIQUE (code),
    CONSTRAINT ck_permissions_scope CHECK (scope IN ('GLOBAL','PROJECT'))
);

CREATE TABLE role_permissions (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_rp_role FOREIGN KEY (role_id) REFERENCES roles(id),
    CONSTRAINT fk_rp_permission FOREIGN KEY (permission_id) REFERENCES permissions(id)
);

CREATE TABLE project_user_roles (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NULL,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    assigned_by BIGINT NULL,
    assigned_date DATETIME2 NOT NULL,
    status NVARCHAR(10) NOT NULL,
    CONSTRAINT uq_pur UNIQUE (project_id, user_id, role_id),
    CONSTRAINT fk_pur_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT fk_pur_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_pur_role FOREIGN KEY (role_id) REFERENCES roles(id),
    CONSTRAINT ck_pur_status CHECK (status IN ('ACTIVE','INACTIVE'))
);
CREATE INDEX ix_pur_user ON project_user_roles(user_id, status);
CREATE INDEX ix_pur_project ON project_user_roles(project_id, status);

CREATE TABLE project_ticket_sequence (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    project_id BIGINT NOT NULL,
    last_sequence BIGINT NOT NULL,
    updated_date DATETIME2 NOT NULL,
    CONSTRAINT uq_pts_project UNIQUE (project_id),
    CONSTRAINT fk_pts_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT ck_pts_seq CHECK (last_sequence >= 0)
);

CREATE TABLE tickets (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    ticket_number NVARCHAR(60) NOT NULL,
    project_id BIGINT NOT NULL,
    sequence_number BIGINT NOT NULL,
    ticket_type NVARCHAR(20) NOT NULL,
    summary NVARCHAR(250) NOT NULL,
    description NVARCHAR(4000) NOT NULL,
    status NVARCHAR(20) NOT NULL,
    assigned_to BIGINT NULL,
    created_by BIGINT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_by BIGINT NULL,
    updated_date DATETIME2 NULL,
    resolved_by BIGINT NULL,
    resolved_date DATETIME2 NULL,
    auto_close_date DATETIME2 NULL,
    closed_date DATETIME2 NULL,
    reopened_by BIGINT NULL,
    reopened_date DATETIME2 NULL,
    reopen_reason NVARCHAR(1000) NULL,
    is_deleted BIT NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT uq_tickets_number UNIQUE (ticket_number),
    CONSTRAINT uq_tickets_project_seq UNIQUE (project_id, sequence_number),
    CONSTRAINT uq_tickets_id_project UNIQUE (id, project_id),
    CONSTRAINT fk_tickets_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT fk_tickets_assignee FOREIGN KEY (assigned_to) REFERENCES users(id),
    CONSTRAINT fk_tickets_creator FOREIGN KEY (created_by) REFERENCES users(id),
    CONSTRAINT ck_tickets_type CHECK (ticket_type IN ('INCIDENT','PROBLEM','ENHANCEMENT')),
    CONSTRAINT ck_tickets_status CHECK (status IN ('NEW','ASSIGNED','IN_PROGRESS','RESOLVED','CLOSED'))
);
CREATE INDEX ix_tickets_project_status ON tickets(project_id, status);
CREATE INDEX ix_tickets_project_type ON tickets(project_id, ticket_type);
CREATE INDEX ix_tickets_project_assignee ON tickets(project_id, assigned_to);
CREATE INDEX ix_tickets_project_creator ON tickets(project_id, created_by);
CREATE INDEX ix_tickets_project_created ON tickets(project_id, created_date);
CREATE INDEX ix_tickets_autoclose ON tickets(status, auto_close_date);

CREATE TABLE incident_details (
    ticket_id BIGINT NOT NULL PRIMARY KEY,
    incident_date DATE NOT NULL,
    users_impacted INT NOT NULL,
    priority NVARCHAR(2) NOT NULL,
    CONSTRAINT fk_incident_ticket FOREIGN KEY (ticket_id) REFERENCES tickets(id),
    CONSTRAINT ck_incident_priority CHECK (priority IN ('P1','P2','P3')),
    CONSTRAINT ck_incident_users CHECK (users_impacted >= 0)
);
CREATE INDEX ix_incident_priority ON incident_details(priority);

CREATE TABLE problem_details (
    ticket_id BIGINT NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    problem_date DATE NOT NULL,
    users_impacted INT NOT NULL,
    incident_ticket_id BIGINT NULL,
    classification NVARCHAR(10) NOT NULL,
    CONSTRAINT fk_problem_ticket FOREIGN KEY (ticket_id, project_id) REFERENCES tickets(id, project_id),
    CONSTRAINT fk_problem_incident FOREIGN KEY (incident_ticket_id, project_id) REFERENCES tickets(id, project_id),
    CONSTRAINT ck_problem_class CHECK (classification IN ('L4')),
    CONSTRAINT ck_problem_users CHECK (users_impacted >= 0)
);

CREATE TABLE enhancement_details (
    ticket_id BIGINT NOT NULL PRIMARY KEY,
    enhancement_date DATE NOT NULL,
    CONSTRAINT fk_enhancement_ticket FOREIGN KEY (ticket_id) REFERENCES tickets(id)
);

CREATE TABLE ticket_assignment_history (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    previous_assignee BIGINT NULL,
    new_assignee BIGINT NOT NULL,
    assigned_by BIGINT NOT NULL,
    assigned_date DATETIME2 NOT NULL,
    comments NVARCHAR(1000) NULL,
    CONSTRAINT fk_tah_ticket FOREIGN KEY (ticket_id, project_id) REFERENCES tickets(id, project_id),
    CONSTRAINT fk_tah_new FOREIGN KEY (new_assignee) REFERENCES users(id)
);
CREATE INDEX ix_tah_ticket ON ticket_assignment_history(ticket_id);

CREATE TABLE worklogs (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    developer_id BIGINT NOT NULL,
    work_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    total_hours DECIMAL(6,2) NOT NULL,
    description NVARCHAR(2000) NOT NULL,
    deleted BIT NOT NULL,
    created_date DATETIME2 NOT NULL,
    updated_date DATETIME2 NULL,
    version BIGINT NOT NULL,
    CONSTRAINT fk_worklog_ticket FOREIGN KEY (ticket_id, project_id) REFERENCES tickets(id, project_id),
    CONSTRAINT fk_worklog_dev FOREIGN KEY (developer_id) REFERENCES users(id),
    CONSTRAINT ck_worklog_hours CHECK (total_hours > 0 AND total_hours <= 24)
);
CREATE INDEX ix_worklog_ticket ON worklogs(project_id, ticket_id);
CREATE INDEX ix_worklog_dev ON worklogs(project_id, developer_id, work_date);

CREATE TABLE worklog_history (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    worklog_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    action NVARCHAR(10) NOT NULL,
    old_value NVARCHAR(3000) NOT NULL,
    changed_by BIGINT NOT NULL,
    changed_date DATETIME2 NOT NULL,
    CONSTRAINT fk_wlh_worklog FOREIGN KEY (worklog_id) REFERENCES worklogs(id)
);
CREATE INDEX ix_wlh_worklog ON worklog_history(worklog_id);

CREATE TABLE attachments (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    original_file_name NVARCHAR(255) NOT NULL,
    stored_file_name NVARCHAR(100) NOT NULL,
    storage_key NVARCHAR(300) NOT NULL,
    file_size BIGINT NOT NULL,
    mime_type NVARCHAR(150) NOT NULL,
    uploaded_by BIGINT NOT NULL,
    uploaded_date DATETIME2 NOT NULL,
    deleted BIT NOT NULL,
    CONSTRAINT uq_attachment_stored UNIQUE (stored_file_name),
    CONSTRAINT fk_attachment_ticket FOREIGN KEY (ticket_id, project_id) REFERENCES tickets(id, project_id)
);
CREATE INDEX ix_attachment_ticket ON attachments(project_id, ticket_id);

CREATE TABLE ticket_history (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    action_type NVARCHAR(40) NOT NULL,
    old_value NVARCHAR(4000) NULL,
    new_value NVARCHAR(4000) NULL,
    comments NVARCHAR(1000) NULL,
    changed_by BIGINT NULL,
    changed_date DATETIME2 NOT NULL,
    CONSTRAINT fk_history_ticket FOREIGN KEY (ticket_id, project_id) REFERENCES tickets(id, project_id)
);
CREATE INDEX ix_history_ticket ON ticket_history(project_id, ticket_id);

CREATE TABLE notifications (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    project_id BIGINT NULL,
    ticket_id BIGINT NULL,
    notification_type NVARCHAR(40) NOT NULL,
    message NVARCHAR(500) NOT NULL,
    is_read BIT NOT NULL,
    created_date DATETIME2 NOT NULL,
    read_date DATETIME2 NULL,
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_notification_project FOREIGN KEY (project_id) REFERENCES projects(id),
    CONSTRAINT fk_notification_ticket FOREIGN KEY (ticket_id) REFERENCES tickets(id)
);
CREATE INDEX ix_notification_user ON notifications(user_id, is_read, created_date);

CREATE TABLE audit_logs (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    action NVARCHAR(60) NOT NULL,
    entity_type NVARCHAR(40) NOT NULL,
    entity_id BIGINT NULL,
    project_id BIGINT NULL,
    actor_id BIGINT NULL,
    details NVARCHAR(2000) NULL,
    created_date DATETIME2 NOT NULL
);
CREATE INDEX ix_audit_created ON audit_logs(created_date);
CREATE INDEX ix_audit_project ON audit_logs(project_id);

CREATE TABLE refresh_tokens (
    id BIGINT IDENTITY(1,1) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash NVARCHAR(64) NOT NULL,
    family_id NVARCHAR(36) NOT NULL,
    issued_date DATETIME2 NOT NULL,
    expires_date DATETIME2 NOT NULL,
    revoked_date DATETIME2 NULL,
    CONSTRAINT uq_refresh_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_user FOREIGN KEY (user_id) REFERENCES users(id)
);
CREATE INDEX ix_refresh_family ON refresh_tokens(family_id);
CREATE INDEX ix_refresh_user ON refresh_tokens(user_id);
