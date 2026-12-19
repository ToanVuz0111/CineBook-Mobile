# Run CineBook Mobile locally

## Get the reviewed foundation

```powershell
git clone https://github.com/ToanVuz0111/CineBook-Mobile.git
cd CineBook-Mobile
git fetch origin
git merge-base --is-ancestor f67b247a468991c0626afd77e810b0d4c31a0379 origin/main
git branch -avv
```

The ancestry check must exit 0. Main merged F05 at `44eae60`. In a fresh clone run **one** row below. If the branch already exists locally use `git switch <branch>`, inspect its upstream and preserve local commits. Keep `feature/foundation-auth` at the reviewed F05 revision.

| Member | Fresh clone | Assignment |
| --- | --- | --- |
| M1 | `git switch --track origin/feature/integration` | I01–I08, integration |
| M2 | `git switch --track origin/feature/movie-catalog` | C01–C07, browsing |
| M3 | `git switch --track origin/feature/booking-tickets` | B01–B09, booking and tickets |

## Android and backend toolchains

Open the repository root in Android Studio with support for AGP 9.3.3. The project does not pin an IDE release. Use the checked-in Gradle 9.5.0 wrapper, daemon JDK 25, Java compile level 11, SDK platform 37, platform-tools and an API 26+ device. The reference emulator is a Pixel 6 AVD running API 37. Start it in Device Manager and confirm `adb devices -l` reports a device. Point the IDE to your SDK using local.properties. Keep the existing Kotlin 2.2.10 Compose plugin and Compose BOM 2026.02.01. Sync with the existing version catalog. [App build](../app/build.gradle.kts) · [Versions](../gradle/libs.versions.toml)

Spring Boot 4.2.0 uses JDK 25 and the backend Maven Wrapper (Maven 3.10.2). Set JAVA_HOME locally and check `java -version`, `.\gradlew.bat --version` and, from backend, `.\mvnw.cmd --version`. A local SQL Server instance needs TCP/IP, SQL login authentication and database compatibility 130+.

## Prepare the isolated database and start the API

1. Each member uses their **own local SQL Server** and a database named `CineBook_Mobile_Test`. This exact name enables the guarded F05 journey. Share an isolated backend/database deliberately only for two-account contention. Keep existing bookings when reusing a test database.
2. In SSMS verify the server and database name before setup. On a fresh local instance create the empty database with `CREATE DATABASE [CineBook_Mobile_Test]` from master. Connect to that database and check `SELECT @@SERVERNAME, DB_NAME()`. For an existing initialized database check its contents before deciding which setup steps are needed.
3. In PowerShell at the repo root set `$server = 'localhost'` and `$testDb = 'CineBook_Mobile_Test'`. Copy **only the $scripts array and foreach loop** from the database guide. It executes steps 1–14 with `sqlcmd -d $testDb -b` and stops on error. The demo database creator and destructive reset script are outside this sequence. In the isolated DB map a local SQL login to a database user and add it to `cinebook_app_role` per the runtime permissions section. Spring SQL initialization is disabled. [Exact scripts and grants](../database/README.md)
4. In a private PowerShell session supply the following process settings. The JDBC default points to the original CineBook database, so set the URL explicitly. The prompt collects the local runtime SQL account. End this shell after use.

```powershell
$env:DB_URL = 'jdbc:sqlserver://localhost:1433;databaseName=CineBook_Mobile_Test;encrypt=true;trustServerCertificate=true'
$sqlCredential = Get-Credential -Message 'Local isolated SQL runtime account'
$env:DB_USERNAME = $sqlCredential.UserName
$env:DB_PASSWORD = $sqlCredential.GetNetworkCredential().Password
cd backend
.\mvnw.cmd spring-boot:run
```

5. From another shell check both probes before any Customer write. Use the default dev profile and port 8080. Stop on an unexpected name or a failed probe.

```powershell
$api = 'http://localhost:8080/api'
Invoke-RestMethod "$api/health"
$db = Invoke-RestMethod "$api/health/database"
if (!$db.connected -or $db.database -cne 'CineBook_Mobile_Test') { throw 'Unexpected database target' }
```

## Connect and verify Android

The debug emulator URL is `http://10.0.2.2:8080/api/`. For USB run `adb reverse tcp:8080 tcp:8080`, set `cinebook.debugApiUrl=http://127.0.0.1:8080/api/` in the user's Gradle properties and rebuild the debug variant. Remove the override to return to the emulator default. The trailing slash matters. Debug cleartext permits the emulator alias and loopback. Ask M1 before adding a LAN host. On Android 17 (API 37), grant Nearby devices/local network access at launch or in app settings. Release uses HTTPS.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.checkHealth=true" "-Pandroid.testInstrumentationRunnerArguments.verifyIsolatedAuth=true"
```

The second command exercises guest navigation, appearance and the live registration/login/Profile/logout flow. It creates one disposable Customer in the confirmed database. To create a separate account manually, open Profile as a guest, choose Register, use a unique disposable username, full name and privately chosen password, then sign in. [F05 results and instrumentation guard](mobile-test-plan.md)

On 19 December 2026 the integration checkout built offline using the existing caches. A forced rerun passed assembleDebug, all 17 JVM tests and lintDebug (20 warnings, zero errors). All six connected tests passed on Pixel 6 API 37 with both flags enabled and zero skips. Both host health probes returned UP. These checks cover this workstation.

## Verified fixtures and renewal

Host HTTP reads on **19 December 2026, approximately 13:38 Asia/Ho_Chi_Minh**, verified the following on CineBook_Mobile_Test. These IDs are local observations. Other databases and later runs require fresh reads.

| Field | Observed result |
| --- | --- |
| Active movie | 2, Inception |
| Scheduled screening | 12, movie 2, room 1, 20 December 2026 at 17:00 +07:00 |
| Available STANDARD | seatId 1, A01, 75,000 VND |
| Available VIP | seatId 21, C01, 110,000 VND |

M3 can pass **showtimeId 12** directly to the feature test host or repository. Recheck movie detail, showtime detail and seats immediately before a run. Choose both available seats, expect an estimate of 185,000 VND, submit SUCCESS once as a disposable Customer and use the returned bookingId to check history/detail. Cancel once while at least 30 minutes remain, verify the refund and reread inventory. This is the proposed two-seat scenario. The earlier live purchase/refund evidence used a different screening. [F02 evidence](mobile-backend-verification.md)

For a fresh fixture, read `movies?status=ACTIVE`, then `showtimes?movieId=<id>&status=SCHEDULED`. Select a start instant comfortably over an hour ahead and check `showtimes/<id>/seats` for available seats of both types. The observed schedule extended only through 20 December. The seed skips populated schedules. If none qualify, mark live checkout BLOCKED and request a fresh screening on the isolated backend through M1. Record the verified IDs, timestamp and database name.

## Troubleshooting and checkpoint workflow

| Symptom | Check |
| --- | --- |
| Health UP but database probe 503 | Confirm TCP port, SQL authentication, explicit JDBC database, user mapping and role. Restart the backend after changing process variables. Windows-authenticated sqlcmd alone cannot verify the runtime login. |
| Host works but device times out | Verify debug URL, ADB reverse for USB, Android 17 permission and backend listener. Rebuild after URL changes. Emulator loopback refers to the emulator itself. |
| SDK, daemon or cache errors | Check local SDK path, platform 37, JDK 25 and writable user Gradle cache. Use the wrapper. Offline builds need already cached pinned dependencies. |

Use the Codex CLI from the repository root or the Codex IDE extension in the opened workspace. Give it one assigned task ID, your branch, AGENTS.md, the acceptance cases and the shared-file boundaries. Ask for scoped changes and actual test results. Each developer verifies their own environment.

Before handoff run `git status --short --untracked-files=all`, review `git diff`, stage named paths, inspect `git diff --cached` and run `git diff --cached --check`. Keep passwords, cookies, CSRF, HTTP dumps, backups, signing files, local.properties, environment files and build outputs out of Git and evidence. Commit and push only on explicit request. Submit the task, SHA, checks, fixture limits and shared integration requests for review. [Integration contracts](mobile-integration-contracts.md)
