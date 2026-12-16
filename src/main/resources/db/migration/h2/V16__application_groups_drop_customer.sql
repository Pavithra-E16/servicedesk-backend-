-- H2 (tests): the constraint names are the ones V7 created, so they can be dropped by name.
-- A ticket may only use a group that is assigned to its customer: the composite key now points at the assignment table.
ALTER TABLE tickets DROP CONSTRAINT fk_tickets_group_customer;
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_group_assignment FOREIGN KEY (application_group_id, customer_id)
    REFERENCES customer_application_groups(application_group_id, customer_id);

ALTER TABLE application_groups DROP CONSTRAINT fk_ag_customer;
ALTER TABLE application_groups DROP CONSTRAINT uq_ag_id_customer;
ALTER TABLE application_groups DROP CONSTRAINT uq_ag_customer_code;
ALTER TABLE application_groups DROP CONSTRAINT uq_ag_customer_name;
DROP INDEX ix_ag_customer;
ALTER TABLE application_groups DROP COLUMN customer_id;
CREATE INDEX ix_ag_project_status ON application_groups(project_id, status);
