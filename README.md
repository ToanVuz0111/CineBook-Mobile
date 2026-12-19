# CineBook Mobile

A three-student native Android project for customers of a single cinema. The MVP runs from finding a movie to booking seats, viewing tickets and cancelling an eligible booking. Admin and Staff continue to use the bundled web application.

## Working locally

Start with [team onboarding](docs/mobile-team-onboarding.md) for branch setup, Android Studio, the isolated SQL Server database, emulator connectivity, build commands and dated fixtures.

The reviewed F01–F05 foundation includes the application-scoped session client, Material 3 shell, appearance preferences, registration, login, Profile and logout. Guest Home works offline. Movie browsing and ticketing are the next feature slices. See the [integration contracts](docs/mobile-integration-contracts.md) for ownership, wire types and navigation callbacks.

## Mobile development

| Document | Use |
| --- | --- |
| [Contributor guide](AGENTS.md) | Branches, ownership and review boundaries |
| [Four-day plan and buffer](docs/mobile-project-plan.md) | Dependencies, handoffs and acceptance gates |
| [Customer requirements](docs/mobile-requirements.md) | Screen behavior and implemented API coverage |
| [Mobile architecture](docs/mobile-architecture.md) | Source inventory, session lifecycle and integration risks |
| [Mobile test plan](docs/mobile-test-plan.md) | Device, API and transaction verification |

The existing [REST contract](docs/api-contract.md), [business rules](docs/business-rules.md) and [booking design](docs/booking-design.md) describe the reused system. Its [upstream repository](https://github.com/ToanVuz0111/CineBook) supplied the backend, SQL, web and documentation from its develop branch. Mobile integration uses `main`.
