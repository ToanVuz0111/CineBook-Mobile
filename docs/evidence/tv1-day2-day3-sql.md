# TV1 Day 2 and Day 3 integration · 17 December 2026

Tested commit `90a1703` on `feature/authentication`. The Maven build passed at 19:34 ICT. Chrome completed 17 checks against the packaged application at 19:36 ICT. All final checks passed.

## SQL Server environment

The local default instance accepted SQL logins on TCP localhost:1433. A read-only preflight found CineBook and no CineBook_Test. Created CineBook_Test at compatibility level 170 and selected it explicitly for `01_auth_tables.sql`, `01_seed_auth.sql` and `00_tv1_auth_only_grants_template.sql` in the [TV2 quick path](../../database/README.md). No reset script was run. All application and fixture writes targeted CineBook_Test.

Verified dbo.Users, dbo.Roles and dbo.UserRoles, with four active seed accounts: admin (ADMIN), staff01 (STAFF), customer01 and customer02 (CUSTOMER). The browser application used a temporary SQL login mapped to cinebook_app_role. Its grants were SELECT/INSERT on Users and UserRoles and SELECT on Roles. A separate temporary Maven login also had DELETE on Users and UserRoles for integration-test cleanup. Passwords were generated for each run and passed through the process environment.

## Maven Wrapper

Ran `.\mvnw.cmd -o package` in backend with CINEBOOK_SQL_TESTS=true and DB_URL selecting CineBook_Test. Java 25 and Spring Boot 4.2.0 built the executable JAR. Counts below come from Surefire.

| Suite | PASS | FAIL/error | SKIPPED |
|---|---:|---:|---:|
| AuthApiTests | 7 | 0 | 0 |
| SecurityFoundationTests | 7 | 0 | 0 |
| SqlServerRegistrationTests | 2 | 0 | 0 |
| CinebookApplicationTests | 1 | 0 | 0 |
| Total | 17 | 0 | 0 |

- `caseInsensitiveConcurrentRegistrationsProduceOneCustomer` passed in 0.983 s against SQL Server. Two concurrent case variants yielded one CUSTOMER and one duplicate result. BCrypt verification passed on the stored account.
- `roleAssignmentFailureLeavesNoUserRow` passed in 0.061 s. A deliberately injected membership error after the real user insert rolled back the SQL transaction. The subsequent database lookup found zero matching users.

## Browser and cleanup

Headless Chrome 159 drove the registration, login and logout forms against the packaged JAR. The health endpoint identified CineBook_Test. A newly registered customer and the seeded staff/admin accounts exercised all nine role/page combinations. Checks included duplicate registration, wrong password, missing and stale CSRF tokens, session ID rotation, refresh, post-logout access and revocation of an already signed-in synthetic account. [Observed results for all 17 checks](tv1-sql-browser.json)

The first browser harness attempt lost access to the registration response body after navigation. The completed run checked the HTTP status and looked up the assigned role in SQL Server. Two test JVMs that retained JDBC connections were stopped and their temporary SQL principals were removed. Final SQL checks found four accounts, zero synthetic tv1-* accounts and zero temporary database users. No application change or outstanding test blocker.
