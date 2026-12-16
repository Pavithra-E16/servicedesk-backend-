-- Phase 3 (1/2): permission metadata columns. Extends the existing PERMISSIONS table;
-- no new role or permission tables. Codes are never renamed. Permissions without a row here (for example a
-- custom one added later) still work and are shown under the "Other" module by the matrix API.
ALTER TABLE permissions ADD module_code NVARCHAR(40) NULL;
ALTER TABLE permissions ADD module_name NVARCHAR(100) NULL;
ALTER TABLE permissions ADD module_group NVARCHAR(60) NULL;
ALTER TABLE permissions ADD module_order INT NULL;
ALTER TABLE permissions ADD permission_name NVARCHAR(100) NULL;
ALTER TABLE permissions ADD action_type NVARCHAR(10) NULL;
ALTER TABLE permissions ADD display_order INT NULL;
ALTER TABLE permissions ADD is_active BIT NOT NULL DEFAULT 1;
