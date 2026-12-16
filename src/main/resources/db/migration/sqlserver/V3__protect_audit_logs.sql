CREATE TRIGGER trg_audit_logs_immutable ON audit_logs
INSTEAD OF UPDATE, DELETE
AS
BEGIN
    THROW 50001, 'audit_logs rows are immutable', 1;
END;
