# CineBook – Cinema Management and Ticket Booking

CineBook is a four-person University Database Lab project for a single cinema. The seven-day MVP targets a browser flow from showtime creation through online or counter sale, eligible cancellation and revenue reconciliation. Database design, constraints, transactional SQL and measured query optimization drive the schedule.

Day 3 integrates authentication, cinema management, booking and revenue reporting on the shared SQL Server schema.

## Stack and repository

Java 25, Spring Boot 4.2.0, Spring Security and JdbcTemplate connect the HTML/CSS/JavaScript frontend to Microsoft SQL Server. Maven copies the contents of `web/` into the application's static resources during the build.

| Directory | Contents |
|---|---|
| backend/ | Spring Boot application and Maven Wrapper |
| database/ | T-SQL scripts organized by purpose |
| web/ | Frontend workspace |
| docs/ | Requirements, rules, architecture, design and evidence |
| presentation/ | Presentation workspace |

## Local setup

1. Install JDK 25 and set `JAVA_HOME` to its installation directory. Start a local SQL Server instance with TCP/IP enabled. The sample URL assumes port 1433. Enable SQL login authentication for the application login.
2. Follow the [database setup and runtime permissions](database/README.md) to initialize the demo database `CineBook` and map a local SQL login to `cinebook_app_role`. Spring SQL initialization is disabled. The same guide covers isolated integration databases and fixtures.
3. From the repository root in PowerShell, set the variables used by [application.properties](backend/src/main/resources/application.properties). Use your instance address and login. [.env.example](.env.example) is a template. The application reads process environment variables.

```powershell
$env:DB_URL = 'jdbc:sqlserver://localhost:1433;databaseName=CineBook;encrypt=true;trustServerCertificate=true'
$env:DB_USERNAME = 'cinebook_app'
$env:DB_PASSWORD = (Get-Credential -UserName $env:DB_USERNAME -Message 'Local SQL login').GetNetworkCredential().Password
Set-Location backend
.\mvnw.cmd --version
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

4. Open `http://localhost:8080/api/health` for application status and `http://localhost:8080/api/health/database` for connectivity in the default local `dev` profile. An explicit profile such as `prod` disables access to the database probe. Check that the latter returns `connected: true` and database `CineBook`. Stop the server with Ctrl+C. On macOS/Linux, export the same environment variables and run `sh ./mvnw` from `backend/` with the same arguments.

### Frontend handoff

Open `http://localhost:8080/` after starting Spring Boot. Edit pages and assets in `web/` and restart the Maven Wrapper run command to refresh the packaged resources. Public pages are `/`, `/login.html` and `/register.html`.

| Entry page | Role | Integration |
|---|---|---|
| /admin/index.html | ADMIN | TV2 cinema management and TV4 revenue reports |
| /staff/index.html | STAFF | TV3 counter sales and TV2 shared showtime operations |
| /customer/index.html | CUSTOMER | TV3 customer booking and ticket history |

All matching areas appear in navigation. Login defaults to ADMIN, then STAFF, then CUSTOMER. Keep shared admin/staff operations within the permissions in the [API contract](docs/api-contract.md). Spring Security enforces both page and API access.

Import `api` from `/js/api.js` for relative paths, e.g. `await api("/api/showtimes")`. Pass `{method: "POST", body: payload}` for a JSON write. The client includes the session cookie, obtains the CSRF header from the server, handles 204 and throws an error with a safe message, status and code. Writes are sent once. A 401 clears the in-memory user and sends an expired private-page session to login; a 403 preserves the session and displays an access error. Call `loadSession()` from `/js/auth.js` to query /me; use `sessionUser()?.roles` after initialization. Login refreshes the token and logout invalidates it.

Use the existing header, `#account-nav`, `#notice` and `/js/page.js` on new pages. Shared Bootstrap buttons, form fields, alerts and responsive layout styles live in `web/css/`. Bootstrap 5.3.3 and the [cinema photograph](https://images.unsplash.com/photo-1489599849927-2ee91cede3ba) are served locally.

## Seven-day roadmap

| Day | Integration milestone |
|---|---|
| 1 | Agree schema, integrity constraints and procedure interfaces for the finalized business rules |
| 2 | Build schema and seed data, session authentication, booking SQL and report fixtures |
| 3 | Connect catalog management, online booking and revenue queries |
| 4 | Connect showtimes, counter sales, cancellation and reporting UI |
| 5 | Integrate browser flows and verify concurrency and index choices |
| 6 | Test a clean rebuild, authorization, rollback, reports and backup/restore |
| 7 | Rehearse setup and demonstrate the verified P0 flows and database evidence |

Member 1 owns security and integration, Member 2 schema and management, Member 3 booking and transactions, and Member 4 reporting and optimization. Daily assignments, scope and route ownership are in the [project plan](docs/project-plan.md), [requirements](docs/requirements.md) and [API contract](docs/api-contract.md).
