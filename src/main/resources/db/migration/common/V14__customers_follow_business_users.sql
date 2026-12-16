-- Customers are the business users of a project: they are created automatically when a user is given the
-- BUSINESS_USER role (see CustomerProvisioningService). Nobody creates customers or customer users by hand.

-- 1. The manual-creation permissions no longer exist. Permission metadata (V10/V11) lives on the permissions
--    row itself, so deleting the row removes it from the permission matrix as well.
DELETE FROM role_permissions
WHERE permission_id IN (SELECT id FROM permissions WHERE code IN ('CUSTOMER_CREATE', 'CUSTOMER_USER_MANAGE'));
DELETE FROM permissions WHERE code IN ('CUSTOMER_CREATE', 'CUSTOMER_USER_MANAGE');

-- 2. Backfill. Every active user who holds BUSINESS_USER in a project and has no customer link there gets one
--    customer (code BU-<userId>, name = full name, made unique with the user id when it is already taken) and one
--    primary link. Existing customers, groups, applications, support members and tickets are not touched.
INSERT INTO business_customers (project_id, customer_name, customer_code, contact_email, status, created_by,
                                created_date)
SELECT x.project_id,
       CASE WHEN NOT EXISTS (SELECT 1 FROM business_customers c
                              WHERE c.project_id = x.project_id AND LOWER(c.customer_name) = LOWER(u.full_name))
                 AND 1 = (SELECT COUNT(*)
                            FROM (SELECT DISTINCT p2.project_id AS project_id, p2.user_id AS user_id
                                    FROM project_user_roles p2
                                    JOIN roles r2 ON r2.id = p2.role_id AND r2.code = 'BUSINESS_USER'
                                    JOIN users u3 ON u3.id = p2.user_id AND u3.active = 1
                                   WHERE p2.status = 'ACTIVE' AND p2.project_id IS NOT NULL
                                     AND NOT EXISTS (SELECT 1 FROM business_customer_users l2
                                                      WHERE l2.project_id = p2.project_id
                                                        AND l2.user_id = p2.user_id)) y
                            JOIN users u2 ON u2.id = y.user_id
                           WHERE y.project_id = x.project_id AND LOWER(u2.full_name) = LOWER(u.full_name))
            THEN u.full_name
            ELSE LEFT(u.full_name, 100) + ' #' + CAST(u.id AS NVARCHAR(20))
       END,
       'BU-' + CAST(u.id AS NVARCHAR(20)),
       u.email,
       'ACTIVE',
       u.id,
       CURRENT_TIMESTAMP
FROM (SELECT DISTINCT pur.project_id AS project_id, pur.user_id AS user_id
        FROM project_user_roles pur
        JOIN roles r ON r.id = pur.role_id AND r.code = 'BUSINESS_USER'
        JOIN users uu ON uu.id = pur.user_id AND uu.active = 1
       WHERE pur.status = 'ACTIVE' AND pur.project_id IS NOT NULL
         AND NOT EXISTS (SELECT 1 FROM business_customer_users l
                          WHERE l.project_id = pur.project_id AND l.user_id = pur.user_id)) x
JOIN users u ON u.id = x.user_id;

INSERT INTO business_customer_users (project_id, customer_id, user_id, customer_user_type, is_primary, status,
                                     created_by, created_date)
SELECT x.project_id, c.id, x.user_id, NULL, 1, 'ACTIVE', x.user_id, CURRENT_TIMESTAMP
FROM (SELECT DISTINCT pur.project_id AS project_id, pur.user_id AS user_id
        FROM project_user_roles pur
        JOIN roles r ON r.id = pur.role_id AND r.code = 'BUSINESS_USER'
        JOIN users uu ON uu.id = pur.user_id AND uu.active = 1
       WHERE pur.status = 'ACTIVE' AND pur.project_id IS NOT NULL
         AND NOT EXISTS (SELECT 1 FROM business_customer_users l
                          WHERE l.project_id = pur.project_id AND l.user_id = pur.user_id)) x
JOIN business_customers c ON c.project_id = x.project_id AND c.customer_code = 'BU-' + CAST(x.user_id AS NVARCHAR(20));

-- 3. A role holder whose links are all INACTIVE (removed in the manual era) gets their oldest link and its
--    customer back, so the list and the role agree.
UPDATE business_customer_users SET status = 'ACTIVE', is_primary = 1, updated_date = CURRENT_TIMESTAMP
WHERE id IN (SELECT MIN(l.id)
               FROM business_customer_users l
               JOIN project_user_roles pur ON pur.project_id = l.project_id AND pur.user_id = l.user_id
                                          AND pur.status = 'ACTIVE'
               JOIN roles r ON r.id = pur.role_id AND r.code = 'BUSINESS_USER'
               JOIN users u ON u.id = l.user_id AND u.active = 1
              WHERE NOT EXISTS (SELECT 1 FROM business_customer_users a
                                 WHERE a.project_id = l.project_id AND a.user_id = l.user_id AND a.status = 'ACTIVE')
              GROUP BY l.project_id, l.user_id);

UPDATE business_customers SET status = 'ACTIVE', updated_date = CURRENT_TIMESTAMP
WHERE status = 'INACTIVE'
  AND EXISTS (SELECT 1 FROM business_customer_users l
                JOIN project_user_roles pur ON pur.project_id = l.project_id AND pur.user_id = l.user_id
                                           AND pur.status = 'ACTIVE'
                JOIN roles r ON r.id = pur.role_id AND r.code = 'BUSINESS_USER'
               WHERE l.customer_id = business_customers.id AND l.status = 'ACTIVE');
