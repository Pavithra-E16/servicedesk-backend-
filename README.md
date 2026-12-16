# Incident, Problem and Enhancement Management – Backend

Java 21, Spring Boot 4.2, Spring Security (JWT), JPA, SQL Server, Flyway.

## Before the first run (SQL Server)

The database login must be able to read and write. If it is a member of `db_denydatareader` or
`db_denydatawriter`, migrations fail with "permission was denied". A server administrator fixes it with:

```sql
USE TicketManagementDB;
ALTER ROLE db_denydatareader DROP MEMBER [ticket-management];
ALTER ROLE db_denydatawriter DROP MEMBER [ticket-management];
```

## Run

Local settings (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`) live in `.env` (git-ignored) in the
project root. Real environment variables override it.

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\ms-21.0.11"
$env:BOOTSTRAP_ADMIN_PASSWORD = "<choose a strong password>"   # first run only
$env:JWT_SECRET = "<random string, at least 32 characters>"   # not needed if set in .env
.\mvnw.cmd spring-boot:run
```

Flyway creates the schema on startup. Hibernate never changes it (`ddl-auto: none`).

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- Health: `http://localhost:8080/actuator/health`

Production: `SPRING_PROFILES_ACTIVE=prod` (JWT_SECRET becomes mandatory, Swagger is off, JSON logs).
Also set `CORS_ALLOWED_ORIGINS` and `ATTACHMENT_DIR` (shared storage if you run several instances).

## Test

`.\mvnw.cmd test` uses H2 in SQL Server mode. To run the integration tests on SQL Server, set
`TEST_DB_URL`, `TEST_DB_USERNAME`, `TEST_DB_PASSWORD` and
`TEST_DB_DRIVER=com.microsoft.sqlserver.jdbc.SQLServerDriver`, pointing at an **empty, disposable** database.

## Permission matrix

SA = SUPER_ADMIN (global), PA = PROJECT_ADMIN, BU = BUSINESS_USER, DEV = DEVELOPER.

| Permission | SA | PA | BU | DEV |
|---|:-:|:-:|:-:|:-:|
| USER_MANAGE, PROJECT_MANAGE, ROLE_MANAGE, PROJECT_ADMIN_ASSIGN, REPORT_CENTRALIZED, AUDIT_VIEW | x | | | |
| PROJECT_VIEW | x | x | x | x |
| PROJECT_CONFIGURE, MEMBER_MANAGE | x | x | | |
| MEMBER_VIEW | x | x | | x |
| TICKET_VIEW_ALL | x | x | | |
| TICKET_VIEW_GROUP | | | | x |
| TICKET_VIEW_OWN | x | x | x | |
| TICKET_CREATE_INCIDENT / PROBLEM / ENHANCEMENT | x | x | x | |
| TICKET_UPDATE, ASSIGN_SELF, ASSIGN_OTHERS, STATUS_UPDATE, RESOLVE | x | x | | x |
| TICKET_BE_ASSIGNED, WORKLOG_CREATE | | | | x |
| TICKET_REOPEN | x | x | | |
| TICKET_REOPEN_OWN | x | x | x | |
| WORKLOG_VIEW | x | x | | x |
| WORKLOG_MANAGE_ALL, ATTACHMENT_DELETE, REPORT_VIEW, REPORT_EXPORT | x | x | | |
| ATTACHMENT_UPLOAD | x | x | x | x |
| DASHBOARD_VIEW | x | x | | x |

Roles and their permissions are data: change them with `PUT /api/roles/{id}/permissions`.

### Which tickets a user sees

- `TICKET_VIEW_ALL`: every ticket of the project.
- `TICKET_VIEW_GROUP` (without VIEW_ALL): tickets of application groups where the user is an ACTIVE support member
  (lead or member), plus tickets assigned to or created by the user. A ticket without an application group is visible
  only to its creator and assignee, so someone with VIEW_ALL has to assign it before a developer can work on it.
- `TICKET_VIEW_OWN`: tickets the user created.

A hidden ticket answers 404. The VIEW_GROUP rule also limits dashboard counts, reports, exports, worklog lists and
notifications (`V13`).

## Behaviour worth knowing

- Reopen is refused from exactly `resolvedDate + 24h`. The closing job runs every minute, so the status
  can show RESOLVED for up to about a minute after the deadline.
- A reopened ticket returns to IN_PROGRESS.
- Closing is automatic only; there is no manual close.
- A role containing MEMBER_MANAGE is an administrator role; granting or removing it needs PROJECT_ADMIN_ASSIGN.
- Persisted timestamps are UTC; ticket-number dates use the project's time zone.

## API examples

```http
POST /api/auth/login
{"username":"superadmin","password":"..."}

POST /api/users
{"email":"jdoe@example.com","fullName":"Jane Doe","password":"Passw0rd!"}

POST /api/projects
{"name":"ORGI Platform","code":"ORGI","timeZone":"Asia/Kolkata","allowOvernightWorklogs":false}

POST /api/projects/1/members
{"userId":2,"roles":["DEVELOPER"]}

POST /api/projects/1/incidents
{"incidentDate":"2026-12-08","summary":"Login fails","description":"HTTP 500","usersImpacted":120,"priority":"P1"}
-> 201 {"ticketNumber":"T1-ORGI-20261208","status":"NEW", ...}

POST /api/projects/1/problems
{"problemDate":"2026-12-08","summary":"Recurring 500","description":"...","usersImpacted":120,"incidentTicketId":1}

POST /api/projects/1/enhancements
{"enhancementDate":"2026-12-08","summary":"Dark mode","description":"..."}

POST /api/projects/1/tickets/1/assign          {}                       (assign to yourself)
POST /api/projects/1/tickets/1/reassign        {"assigneeId":3,"comments":"handover"}
PATCH /api/projects/1/tickets/1/status         {"status":"IN_PROGRESS"}
POST /api/projects/1/tickets/1/worklogs
{"workDate":"2026-12-08","startTime":"09:30","endTime":"12:00","description":"Analysis"}
POST /api/projects/1/tickets/1/resolve         {"comments":"Fixed"}
POST /api/projects/1/tickets/1/reopen          {"reason":"Still failing"}
POST /api/projects/1/tickets/1/attachments     (multipart field "file")
GET  /api/projects/1/reports/tickets?format=xlsx&status=RESOLVED&createdFrom=2026-12-01
```

Error shape:

```json
{"timestamp":"2026-12-08T08:00:00Z","status":409,"errorCode":"REOPEN_WINDOW_EXPIRED",
 "message":"The reopen window has closed or the ticket changed","details":[],"path":"/api/projects/1/tickets/1/reopen"}
```

## Phase 2 – Customers, application groups and support teams

Hierarchy: **Project → Business users (customers, created automatically) → Application groups → Applications → Support team**.
Customers are not created by hand: every user holding the `BUSINESS_USER` role in a project is a customer of that project
(see "Customers follow business users" below).
Everything is project-scoped and reuses Phase 1 users, roles, JWT, project context, audit log and error format.
Migrations: `V7` (tables, ticket columns), `V8` (permissions), `V9` (one active support lead per group; separate
SQL Server and H2 versions).

| Table | Purpose |
|---|---|
| `business_customers` | The customer a business user stands for (not a login). Created and kept in step automatically; unique per project: code, and name (case-insensitive). Code is permanent. |
| `business_customer_users` | Links the business user to the customer (primary). One row per (customer, user); written only by auto-provisioning; losing the role sets `INACTIVE`, regaining it reactivates. |
| `applications` | Project applications; unique code per project. May be linked to several groups. |
| `application_groups` | Project level: created once, assigned to any number of business users. Code and name unique per project (case-insensitive). |
| `customer_application_groups` | Assignment of a group to a customer (business user). One row per (group, customer); unassigning sets `INACTIVE`, assigning again reactivates the same row. (`V15`/`V16`) |
| `application_group_applications` | Group ↔ application link, unique per pair. |
| `application_group_support_members` | Group ↔ internal user, with `SUPPORT_LEAD` / `SUPPORT_MEMBER`. Unique per (group, user); at most one active lead per group (unique index). |
| `tickets` (4 new nullable columns) | `customer_id`, `application_group_id`, `application_id`, `customer_user_id`. |

Composite foreign keys `(id, project_id)` stop rows crossing projects, and the key `tickets(application_group_id, customer_id)
-> customer_application_groups` stops a ticket pairing a group with a customer it was never assigned to. Nothing is
cascade-deleted; "delete" endpoints deactivate and the audit log keeps history.

**Groups are project level (V15/V16).** Before, every group belonged to one customer. Now a group is created once, gets its
applications and support team once, and is assigned to one or many business users; a user can have many groups. V15 adds
the assignment table, back-fills one ACTIVE assignment per existing group, and makes group code and name unique per project.
Groups that collided only because the old uniqueness was per customer are renamed, never merged: the group with the lowest id
keeps its code and name, later ones become `<code>-<customerId>` and `<name> (<customerName>)`; every rename is recorded in the
audit log as `APPLICATION_GROUP_MIGRATION_RENAMED`. V16 (SQL Server and H2 variants) moves the ticket key to the assignment
table and drops `application_groups.customer_id`; on SQL Server it looks the constraint names up in the catalog.

### Permissions (project scope)

| Permission | SA | PA | BU | DEV |
|---|:-:|:-:|:-:|:-:|
| CUSTOMER_VIEW, APPLICATION_VIEW, APPLICATION_GROUP_VIEW | x | x | x | x |
| APPLICATION_GROUP_SUPPORT_VIEW | x | x | | x |
| CUSTOMER_UPDATE (description, phone, address) | x | x | | |
| APPLICATION_CREATE / UPDATE | x | x | | |
| APPLICATION_GROUP_CREATE / UPDATE / APPLICATION_MANAGE | x | x | | |
| APPLICATION_GROUP_CUSTOMER_MANAGE (assign / unassign business users; granted to every role that has APPLICATION_GROUP_UPDATE) | x | x | | |
| APPLICATION_GROUP_SUPPORT_ADD / UPDATE / REMOVE | x | x | | |

A caller **without** `TICKET_VIEW_ALL` or `TICKET_VIEW_GROUP` (business users) sees only themselves (their own customer); other
customers, their groups and applications answer 404. Roles remain data (`PUT /api/roles/{id}/permissions`).

### Endpoints (all under `/api/projects/{projectId}`)

- Customers (read-mostly): `GET /customers`, `GET|PUT /customers/{id}`. No create, delete or status endpoint.
- Customer users: `GET /customers/{id}/users` (read-only),
  `GET /users/search?purpose=SUPPORT&q=`
- Applications: `POST|GET /applications`, `GET|PUT /applications/{id}`, `PATCH /applications/{id}/status`
- Groups (project level): `POST|GET /application-groups` (`POST` body `{groupName, groupCode, description, customerIds?}`;
  `GET ?q&status&customerId&page&size&sort`), `GET|PUT /application-groups/{id}`, `PATCH .../status`
- Assignment, from the group: `GET /application-groups/{id}/customers?includeInactive`,
  `POST /application-groups/{id}/customers` (`{"customerIds":[..]}`, all-or-nothing, 409 if already assigned),
  `DELETE /application-groups/{id}/customers/{customerId}` (soft unassign)
- Assignment, from the business user: `GET|POST /customers/{id}/application-groups` (`POST` body `{"groupIds":[..]}`),
  `DELETE /customers/{id}/application-groups/{groupId}`
- Group applications: `POST|GET /application-groups/{id}/applications` (POST takes `{"applicationIds":[..]}`),
  `DELETE .../applications/{associationId}`
- Support team: `POST|GET /application-groups/{id}/support-members`, `PUT|DELETE .../support-members/{memberId}`,
  `GET /support-users/{userId}/application-groups`, `GET /tickets/{ticketId}/support-team`

```http
POST /api/projects/1/application-groups                              (once per project; customerIds optional)
{"groupName":"Web Support","groupCode":"WEB","customerIds":[10,11]}

POST /api/projects/1/application-groups/20/customers                 (assign to more business users later)
{"customerIds":[12]}

POST /api/projects/1/application-groups/20/support-members          (all-or-nothing)
{"members":[{"userId":7,"supportRole":"SUPPORT_LEAD"},{"userId":8}]}

PUT  /api/projects/1/application-groups/20/support-members/55
{"supportRole":"SUPPORT_LEAD"}                                       (demotes the current lead)

POST /api/projects/1/incidents                                       (classification is optional)
{"incidentDate":"2026-12-08","summary":"Login fails","description":"HTTP 500","usersImpacted":5,"priority":"P2",
 "customerContext":{"applicationGroupId":20,"applicationId":31,"customerUserId":12}}
```

### Customers follow business users

- A user is a customer of project P while they hold an ACTIVE `BUSINESS_USER` role in P and are an active user.
  Binding the role (`POST /members`, `PUT /members/{u}/roles`) creates the customer (name = full name, contact email =
  email, code from the username, unique per project) and a primary `business_customer_users` link. An existing link is
  reused and reactivated.
- Removing the role or the membership, or deactivating the user, sets the link and the customer `INACTIVE`; nothing is
  deleted, so groups, applications, support teams and tickets keep their references. Renaming the user or changing the
  email updates the customer's name and contact email. (A customer shared by several users from the manual era is not
  renamed, and stays `ACTIVE` while any of its users holds the role.)
- `GET /customers` lists only users with the role in the project, with `userId`, `username`, `fullName`, `groupCount`
  and `applicationCount`; search matches name, code, email and username; sortable by name, code, email, username.
  `GET /customers/{id}` returns `customer`, `user`, `users`, `applicationGroups` and `counts`.
- `PUT /customers/{id}` edits only description, phone and address. There is no manual customer status endpoint: status
  is derived from the role and the user, so a manual toggle would only be overwritten.
- Migration `V14` removes `CUSTOMER_CREATE` and `CUSTOMER_USER_MANAGE` and backfills a customer for every active
  `BUSINESS_USER` role holder that had none.

### Business rules chosen (change in code if the business decides otherwise)

- **Customers:** see "Customers follow business users". **Support eligibility:** active user holding `TICKET_BE_ASSIGNED` in the project
  (DEVELOPER by default), the same rule Phase 1 applies to ticket assignees.
- An application may be reused by several groups.
- A group may have no lead. Adding a lead while one exists is a 409; changing a member to lead via `PUT` demotes the old one.
- Ticket `customerContext`: the customer is derived from the group; the application must be active in that group; the
  customer user must belong to that customer; inactive customers/groups are refused. On update, omit the field to keep the
  classification, send `{}` to clear it. Assignment rules are unchanged: the group's team is *offered*
  (`/tickets/{id}/support-team`) but any active project developer can still be assigned.

## Phase 3 - Role permission matrix

Extends the existing `roles`, `permissions`, `role_permissions` and `project_user_roles` tables. No new role or
permission tables; no permission code was renamed.

**Database (V10):** `permissions` gained `module_code`, `module_name`, `module_group`, `module_order`,
`permission_name`, `action_type` (ADD/EDIT/DELETE/VIEW/SPECIAL), `display_order`, `is_active`. The matrix is built
from this metadata. A permission without metadata appears under module `OTHER`.

**Endpoints** (all need global `ROLE_MANAGE`; 401 without a token, 403 without the permission):

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/roles` | roles with their permission codes (any authenticated user) |
| GET | `/api/roles/{roleId}/permissions` | assigned permission codes |
| PUT | `/api/roles/{roleId}/permissions` | save; body `{"permissionCodes":[...],"projectId":10}` (`permissions` also accepted); returns the role |
| GET | `/api/permissions` | catalog with module/action metadata |
| GET | `/api/permissions/matrix?roleId=&projectId=` | the matrix |
| PUT | `/api/permissions/matrix` | body `{"roleId":5,"projectId":10,"permissionCodes":[...]}`; returns the updated matrix |

Each module has `permissions` (Add, Edit, Delete, View order) and `advancedPermissions` (SPECIAL, independent),
plus `selectionState` ALL / SOME / NONE. The submitted codes are the exact new set; duplicates collapse.

**Rules:** SUPER_ADMIN (built-in global role) is protected (403); a project role cannot hold a global permission
(400); a caller can only grant global permissions they hold (403); ROLE_MANAGE cannot be removed from a system role;
a global role with `projectId`, or an unknown project, is rejected. Roles are shared by every project that uses them,
so a change affects all projects (`affectsAllProjects`); `projectId` only validates access and reports member count.

**Runtime:** permissions are read from the database on every request, so a change applies to the next request with
the same JWT. `/api/auth/me` shows current effective permissions. **Audit:** `ROLE_PERMISSIONS_CHANGED` with
`role=..; added=[..]; removed=[..]`, actor and project.
