-- At most one active SUPPORT_LEAD per application group, enforced by the database.
CREATE UNIQUE INDEX uq_agsm_one_active_lead ON application_group_support_members(application_group_id)
    WHERE support_role = 'SUPPORT_LEAD' AND status = 'ACTIVE';
