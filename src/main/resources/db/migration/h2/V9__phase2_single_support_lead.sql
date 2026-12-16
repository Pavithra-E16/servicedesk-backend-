-- H2 (tests only): same rule as SQL Server's filtered unique index
--   CREATE UNIQUE INDEX ... ON (application_group_id) WHERE support_role = 'SUPPORT_LEAD' AND status = 'ACTIVE'.
-- H2 in SQL Server mode allows a single NULL per unique index (like SQL Server), so a NULL-based trick cannot
-- be used. lead_key is 0 for an active lead and the user id otherwise; (application_group_id, lead_key) is
-- therefore unique per non-lead row (the (group, user) constraint already guarantees that) and allows at most
-- one active lead per group.
ALTER TABLE application_group_support_members ADD lead_key BIGINT
    GENERATED ALWAYS AS (CASE WHEN support_role = 'SUPPORT_LEAD' AND status = 'ACTIVE' THEN 0 ELSE support_user_id END);
CREATE UNIQUE INDEX uq_agsm_one_active_lead ON application_group_support_members(application_group_id, lead_key);
