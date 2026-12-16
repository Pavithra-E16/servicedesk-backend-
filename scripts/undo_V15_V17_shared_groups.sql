/*
  Undo Flyway migrations V15, V16 and V17 (shared, project-level application groups) on SQL Server.
  Brings the schema back to V14: every application group belongs to exactly one customer again.

  NOT run automatically. Run it by hand, once, in SSMS / sqlcmd, against TicketManagementDB.
  1. TAKE A FULL BACKUP FIRST.
  2. Stop the application.
  3. Run section A alone first (it only reads) and read the output.
  4. Run the whole script. It is one transaction: any problem rolls everything back.

  Decisions the script makes (change them below if you disagree):
  - A group linked to several customers keeps ONE owner: the lowest-id ACTIVE link, else the lowest-id link.
    The other links are lost (they are listed in section A before anything changes).
  - A group with no link at all cannot have an owner. The script stops; link it, or delete it, and run again.
  - A ticket whose customer is not the group's chosen owner would break the restored foreign key.
    With @ReassignTickets = 0 (default) the script stops. With 1 it moves the ticket to the owner customer
    and clears customer_user_id (the user belonged to the old customer).
  - Group renames made by V15 (audit_logs action APPLICATION_GROUP_MIGRATION_RENAMED) are NOT reverted;
    audit_logs is protected. Section A lists them if you want to rename by hand.
*/
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @ReassignTickets BIT = 0;

---------------------------------------------------------------- A. checks (read only)
IF OBJECT_ID('dbo.application_group_customers') IS NULL
    THROW 50001, 'application_group_customers does not exist: V15 is not applied, nothing to undo.', 1;
IF COL_LENGTH('dbo.application_groups', 'customer_id') IS NOT NULL
    THROW 50002, 'application_groups.customer_id already exists: V17 is not applied. Do not run this script.', 1;

PRINT '--- Flyway rows that will be removed';
SELECT installed_rank, version, description, success FROM dbo.flyway_schema_history
WHERE version IN ('15', '16', '17') ORDER BY installed_rank;

-- chosen owner per group: lowest-id ACTIVE link, else lowest-id link
IF OBJECT_ID('tempdb..#owner') IS NOT NULL DROP TABLE #owner;
SELECT g.id AS group_id, g.project_id, o.customer_id
INTO #owner
FROM dbo.application_groups g
OUTER APPLY (
    SELECT TOP 1 l.customer_id
    FROM dbo.application_group_customers l
    WHERE l.application_group_id = g.id
    ORDER BY CASE WHEN l.status = 'ACTIVE' THEN 0 ELSE 1 END, l.id
) o;

PRINT '--- BLOCKING: groups with no link (no owner can be chosen)';
SELECT g.id, g.project_id, g.group_code, g.group_name, g.status
FROM dbo.application_groups g JOIN #owner o ON o.group_id = g.id WHERE o.customer_id IS NULL;

PRINT '--- Groups linked to several customers (only the chosen owner is kept)';
SELECT g.id AS group_id, g.group_code, o.customer_id AS kept_customer_id,
       STUFF((SELECT ',' + CAST(l.customer_id AS VARCHAR(20)) + '(' + l.status + ')'
              FROM dbo.application_group_customers l
              WHERE l.application_group_id = g.id AND l.customer_id <> o.customer_id
              FOR XML PATH('')), 1, 1, '') AS dropped_links
FROM dbo.application_groups g JOIN #owner o ON o.group_id = g.id
WHERE (SELECT COUNT(*) FROM dbo.application_group_customers l WHERE l.application_group_id = g.id) > 1;

PRINT '--- BLOCKING unless @ReassignTickets = 1: tickets whose customer is not the group owner';
SELECT t.id AS ticket_id, t.ticket_number, t.application_group_id, t.customer_id AS ticket_customer_id,
       o.customer_id AS owner_customer_id
FROM dbo.tickets t JOIN #owner o ON o.group_id = t.application_group_id
WHERE t.application_group_id IS NOT NULL AND (t.customer_id IS NULL OR t.customer_id <> o.customer_id);

PRINT '--- Group renames made by V15 (not reverted)';
SELECT entity_id AS group_id, details FROM dbo.audit_logs
WHERE action = 'APPLICATION_GROUP_MIGRATION_RENAMED' ORDER BY id;

IF EXISTS (SELECT 1 FROM #owner WHERE customer_id IS NULL)
    THROW 50003, 'Some groups have no customer link. Link or delete them (see the BLOCKING list above), then run again.', 1;
IF @ReassignTickets = 0 AND EXISTS (
    SELECT 1 FROM dbo.tickets t JOIN #owner o ON o.group_id = t.application_group_id
    WHERE t.application_group_id IS NOT NULL AND (t.customer_id IS NULL OR t.customer_id <> o.customer_id))
    THROW 50004, 'Some tickets use a customer that is not their group owner. Set @ReassignTickets = 1 or fix them.', 1;

---------------------------------------------------------------- B. undo (one transaction)
BEGIN TRY
    BEGIN TRAN;

    -- V17 undone: the tickets foreign key that points at the link table goes first
    ALTER TABLE dbo.tickets DROP CONSTRAINT fk_tickets_group_customer;
    DROP INDEX ix_ag_project_status ON dbo.application_groups;

    -- the owner column comes back, filled from the chosen links
    ALTER TABLE dbo.application_groups ADD customer_id BIGINT NULL;
    EXEC('UPDATE g SET g.customer_id = o.customer_id
          FROM dbo.application_groups g JOIN #owner o ON o.group_id = g.id');
    EXEC('ALTER TABLE dbo.application_groups ALTER COLUMN customer_id BIGINT NOT NULL');

    IF @ReassignTickets = 1
        EXEC('UPDATE t SET t.customer_id = o.customer_id, t.customer_user_id = NULL
              FROM dbo.tickets t JOIN #owner o ON o.group_id = t.application_group_id
              WHERE t.application_group_id IS NOT NULL AND (t.customer_id IS NULL OR t.customer_id <> o.customer_id)');

    -- V15 undone: per-project uniqueness out, per-customer uniqueness and constraints back (as in V7)
    ALTER TABLE dbo.application_groups DROP CONSTRAINT uq_ag_project_code;
    ALTER TABLE dbo.application_groups DROP CONSTRAINT uq_ag_project_name;
    EXEC('ALTER TABLE dbo.application_groups ADD CONSTRAINT uq_ag_id_customer UNIQUE (id, customer_id)');
    EXEC('ALTER TABLE dbo.application_groups ADD CONSTRAINT uq_ag_customer_code UNIQUE (customer_id, group_code)');
    EXEC('ALTER TABLE dbo.application_groups ADD CONSTRAINT uq_ag_customer_name UNIQUE (customer_id, group_name)');
    EXEC('ALTER TABLE dbo.application_groups ADD CONSTRAINT fk_ag_customer
          FOREIGN KEY (customer_id, project_id) REFERENCES dbo.business_customers(id, project_id)');
    EXEC('CREATE INDEX ix_ag_customer ON dbo.application_groups(project_id, customer_id, status)');
    EXEC('ALTER TABLE dbo.tickets ADD CONSTRAINT fk_tickets_group_customer
          FOREIGN KEY (application_group_id, customer_id) REFERENCES dbo.application_groups(id, customer_id)');

    DROP TABLE dbo.application_group_customers;

    -- Flyway forgets V15-V17 and the schema is at V14 again
    DELETE FROM dbo.flyway_schema_history WHERE version IN ('15', '16', '17');

    COMMIT TRAN;
    PRINT 'Done. Schema is back at V14.';
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRAN;
    THROW;
END CATCH;

---------------------------------------------------------------- C. check afterwards
SELECT MAX(CAST(version AS INT)) AS flyway_version FROM dbo.flyway_schema_history WHERE success = 1 AND version IS NOT NULL;
EXEC('SELECT COUNT(*) AS groups_without_owner FROM dbo.application_groups WHERE customer_id IS NULL');
