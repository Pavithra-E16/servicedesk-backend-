-- SQL Server: every constraint and index that involves application_groups.customer_id is looked up in the catalog
-- (sys.foreign_keys, sys.key_constraints, sys.indexes) instead of being dropped by a remembered name.

DECLARE @sql NVARCHAR(MAX) = N'';

-- Foreign keys of tickets that reference application_groups(..., customer_id) (the old (group, customer) pair key).
SELECT @sql += N'ALTER TABLE dbo.tickets DROP CONSTRAINT ' + QUOTENAME(fk.name) + N'; '
FROM sys.foreign_keys fk
WHERE fk.parent_object_id = OBJECT_ID(N'dbo.tickets')
  AND fk.referenced_object_id = OBJECT_ID(N'dbo.application_groups')
  AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
              JOIN sys.columns c ON c.object_id = fkc.referenced_object_id AND c.column_id = fkc.referenced_column_id
              WHERE fkc.constraint_object_id = fk.object_id AND c.name = N'customer_id');

-- The foreign key from application_groups.customer_id to business_customers.
SELECT @sql += N'ALTER TABLE dbo.application_groups DROP CONSTRAINT ' + QUOTENAME(fk.name) + N'; '
FROM sys.foreign_keys fk
WHERE fk.parent_object_id = OBJECT_ID(N'dbo.application_groups')
  AND EXISTS (SELECT 1 FROM sys.foreign_key_columns fkc
              JOIN sys.columns c ON c.object_id = fkc.parent_object_id AND c.column_id = fkc.parent_column_id
              WHERE fkc.constraint_object_id = fk.object_id AND c.name = N'customer_id');

-- Unique constraints that include customer_id (the per-customer code, name and (id, customer_id) keys).
SELECT @sql += N'ALTER TABLE dbo.application_groups DROP CONSTRAINT ' + QUOTENAME(kc.name) + N'; '
FROM sys.key_constraints kc
WHERE kc.parent_object_id = OBJECT_ID(N'dbo.application_groups') AND kc.type = 'UQ'
  AND EXISTS (SELECT 1 FROM sys.index_columns ic
              JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
              WHERE ic.object_id = kc.parent_object_id AND ic.index_id = kc.unique_index_id AND c.name = N'customer_id');

-- Plain indexes that include customer_id.
SELECT @sql += N'DROP INDEX ' + QUOTENAME(i.name) + N' ON dbo.application_groups; '
FROM sys.indexes i
WHERE i.object_id = OBJECT_ID(N'dbo.application_groups')
  AND i.is_primary_key = 0 AND i.is_unique_constraint = 0 AND i.type > 0
  AND EXISTS (SELECT 1 FROM sys.index_columns ic
              JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
              WHERE ic.object_id = i.object_id AND ic.index_id = i.index_id AND c.name = N'customer_id');

EXEC sp_executesql @sql;
GO

-- A ticket may only use a group that is assigned to its customer. Existing tickets already satisfy this because
-- V15 created one assignment per group for the customer the group belonged to.
ALTER TABLE dbo.tickets ADD CONSTRAINT fk_tickets_group_assignment FOREIGN KEY (application_group_id, customer_id)
    REFERENCES dbo.customer_application_groups(application_group_id, customer_id);
GO

ALTER TABLE dbo.application_groups DROP COLUMN customer_id;
GO

CREATE INDEX ix_ag_project_status ON dbo.application_groups(project_id, status);
