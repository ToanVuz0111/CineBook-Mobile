# CineBook Mobile contributor guide

Build a Customer-only Android MVP against the existing Spring session API. Use [the requirements](docs/mobile-requirements.md) to determine feature scope and [the project plan](docs/mobile-project-plan.md) to decide when work can start.

| Owner | Branch | Responsibility |
| --- | --- | --- |
| Member 1 (I01–I08) | `feature/integration` | Gradle and manifest, manual DI, network/session/CSRF, DataStore theme, navigation, Login, Register, Profile, Logout, backend verification and final integration |
| Member 2 (C01–C07) | `feature/movie-catalog` | Movie/showtime Retrofit APIs, DTOs, repositories, Home, Search, Movie Detail and Showtime Selection |
| Member 3 (B01–B09) | `feature/booking-tickets` | Seat inventory and booking APIs, DTOs and repository, seats, checkout, simulated payment, success, history, details and cancellation |

Integrate on `main`. Do not create a develop branch. Keep feature/foundation-auth at the reviewed F05 checkpoint. The three delivery branches start from the reviewed foundation merge on main. Follow the [team onboarding guide](docs/mobile-team-onboarding.md) and [integration contracts](docs/mobile-integration-contracts.md). Keep feature changes in the owner's scope. Request shared route, dependency, network or backend changes through Member 1. Member 1 coordinates merges and verifies both feature handoffs on the combined build.

Use Kotlin, Compose Material 3, MVVM, StateFlow and coroutines. Follow [the architecture](docs/mobile-architecture.md) for injection, navigation and session handling. Send Customer writes through the shared client. Keep SQL access, authorization, pricing and refund decisions on the server. Room favorites are optional after MVP acceptance.

Use local settings for machine paths and secrets. Keep credentials, cookies, CSRF tokens, signing material and unredacted HTTP logs out of changes and test evidence. Preserve the original backend docs and API contract. Check git status, review the diff and run relevant cases in [the test plan](docs/mobile-test-plan.md) before handoff. Report which checks actually ran.

Use the version catalog for dependency changes. M1 maintains CineBookApplication, AppContainer, the shared Moshi DTOs in data/model, NetworkError in data/remote, preferences in data/local and the navigation graph. M2 and M3 own their respective wire types, API interfaces and repositories within the shared data package structure, and their feature ViewModels and presentation state under ui. Keep amounts in integer VND and convert ISO timestamps to cinema time only for display.

Use constructor injection and Lifecycle ViewModel factories. Expose immutable StateFlow from feature ViewModels, collect at the route with collectAsStateWithLifecycle and pass callbacks down. Use the package map and load/empty/error conventions in the architecture guide. F04 owns Retrofit construction, the cookie jar and CSRF lifecycle. Commits and pushes require an explicit request.

## F04 shared entry points

Inject AppContainer.session into feature repositories. Create Retrofit interface calls inside SessionManager.read or SessionManager.write. M1 registers graph destinations and factories, M2 supplies browsing screens and M3 supplies booking and ticket screens. Use the shared Material components, theme roles and CinemaSpacing. The route and booking draft contracts and request examples are in [the architecture guide](docs/mobile-architecture.md#f04-feature-integration).
