# CineBook Mobile

A three-student native Android project for customers of a single cinema. The MVP runs from finding a movie to booking seats, viewing tickets and cancelling an eligible booking. Admin and Staff continue to use the bundled web application.

## F01 baseline

| Area | Finding in this checkout |
| --- | --- |
| Android | One Gradle module, `:app`, package `com.cinebook.mobile`. MainActivity renders a greeting in a Material 3 scaffold. A Compose theme, preview, launcher assets and example JVM/instrumentation tests exist. All Customer screens, repositories, navigation and session handling are pending. |
| Build | Gradle wrapper 9.5.0, AGP 9.3.3, Kotlin Compose compiler plugin 2.2.10 (catalog Kotlin setting), Compose BOM 2026.02.01, Activity Compose 1.13.0, Lifecycle Runtime KTX 2.11.0 and Core KTX 1.19.1. Material 3 follows the BOM. Compile/target SDK 37, minimum 26, Java source/target 11, Gradle daemon JDK 25. |
| Server | Separate Maven project using Java 25, Spring Boot 4.2.0, Spring MVC, Security, validation, JdbcTemplate and the Microsoft SQL Server driver. Maven packages the existing web assets and reporting queries. |
| Database | SQL Server schema, catalog seeds, integrity indexes, scheduling trigger, transactional booking/refund procedures, grants and test fixtures are present. Spring SQL initialization is disabled. |
| Git | At inspection, clean `main` at `909fecd`, matching local `origin/main`. These were the only branch refs listed. Ignore rules cover build outputs, IDE files, local.properties, environment files (except .env.example), local Spring settings, SQL backups/data and signing keys. Git reported no tracked paths matching ignore rules. |

Build declarations live in [the version catalog](gradle/libs.versions.toml), [app configuration](app/build.gradle.kts) and [Gradle wrapper](gradle/wrapper/gradle-wrapper.properties). The backend and SQL findings come from static source inspection. Builds, deployed grants, device connectivity and live transactions still need verification.

## Working locally

The F04 app opens on Home without making a network request. Use Appearance in the top bar to choose Dark (default), Light or System. My Tickets and Profile lead signed-out users to the Login placeholder.

1. Open the repository root in Android Studio with SDK 37 and the configured Gradle daemon toolchain available. From PowerShell, run `.\gradlew.bat assembleDebug testDebugUnitTest lintDebug`. Launch the app on an API 26+ device.
2. For the API, prepare SQL Server with compatibility level 130 or higher. Follow the ordered schema, seed, procedure and grant instructions for the chosen local database. Supply `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` through local environment settings. [Database setup](database/README.md)
3. Set the local JDBC target to CineBook_Mobile_Test. From `backend/`, run `.\mvnw.cmd spring-boot:run` with JDK 25. Check `GET /api/health` on host port 8080 and confirm the database name via `GET /api/health/database` before any test write. Debug uses `http://10.0.2.2:8080/api/` on the emulator. A USB device can use `adb reverse tcp:8080 tcp:8080` and the user Gradle property `cinebook.debugApiUrl=http://127.0.0.1:8080/api/`. [Backend guide](README-backend.md)
4. Run `.\gradlew.bat connectedDebugAndroidTest` for shell instrumentation. With the backend running, append `"-Pandroid.testInstrumentationRunnerArguments.checkHealth=true"` to exercise read-only health through the Android client.

On an API 37+ emulator using the default debug URL, launch CineBook and choose Allow in the Nearby devices permission dialog before running instrumentation. If previously denied, enable Nearby devices in CineBook's app settings. API 26–36 use the existing Internet permission. [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)

## Mobile development

| Document | Use |
| --- | --- |
| [Contributor guide](AGENTS.md) | Branches, ownership and review boundaries |
| [Four-day plan and buffer](docs/mobile-project-plan.md) | Dependencies, handoffs and acceptance gates |
| [Customer requirements](docs/mobile-requirements.md) | Screen behavior and implemented API coverage |
| [Mobile architecture](docs/mobile-architecture.md) | Source inventory, session lifecycle and integration risks |
| [Mobile test plan](docs/mobile-test-plan.md) | Device, API and transaction verification |

The existing [REST contract](docs/api-contract.md), [business rules](docs/business-rules.md) and [booking design](docs/booking-design.md) describe the reused system. Its [upstream repository](https://github.com/ToanVuz0111/CineBook) supplied the backend, SQL, web and documentation from its develop branch. Mobile integration uses `main`.
