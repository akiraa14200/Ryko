# Yōkai module compatibility audit

Audited against the Ryko branch at `9e240da1720fe1fc83920b9626888777c6f0d28a` and the pinned Yōkai source revision `46640b0967116ab5359e0f5d5803163e76fbed48`.

## Verified project differences

| Area | Ryko | Yōkai | Integration consequence |
|---|---|---|---|
| Gradle wrapper | 9.7.0 | 8.14.4 | Do not replace Ryko's wrapper globally. Test Yōkai build logic under the host Gradle before enabling modules. |
| Project settings | One version catalog; `:app`, `:anisync-social` | Three extra catalogs; `:app`, `:core:archive`, `:core:main`, `:data`, `:domain`, `:i18n`, `:presentation:core`, `:source:api` | Module inclusion requires deliberate catalog and plugin alias migration. |
| Android app | `:app` is Ryko's application | `:app` is a standalone Yōkai application with its own ID, manifest, build variants and services | Yōkai `:app` cannot be added as a library or embedded as another installed app. |
| UI | Jetpack Compose navigation | Yōkai app uses its own app-level navigation and a mix of Android UI libraries; reusable `:presentation:core` is not the full app UI | Preserve the original UI by adapting its real app screens/navigation, not by drawing a lookalike Compose screen. |
| Database | Ryko Room manga tables | Yōkai SQLDelight data module | Keep Yōkai's database initially; define a one-way/explicit sync boundary before attempting shared storage. |
| DI | Ryko Hilt | Yōkai Koin/Injekt | Avoid global DI replacement; isolate Yōkai's container behind a Reader host boundary. |
| Network | Ryko OkHttp | Yōkai OkHttp 5.4.0 and source-specific networking | Resolve dependency versions and clients explicitly; don't silently share clients with different interceptors. |
| Sources | Ryko extension registry/search scaffolding | Yōkai source API and loader dependencies | The source API alone is insufficient; runtime, models, network, DI and extension compatibility are required. |

## Yōkai reusable module graph

- `:source:api`: extension-facing source contracts and models. It depends on `:core:main`, Koin/Injekt, RxJava, Jsoup, AndroidX preferences and coroutines.
- `:core:main`: shared core utilities, serialization, OkHttp 5.4.0, Koin/Injekt, QuickJS and file utilities.
- `:domain`: use cases and domain abstractions; depends on `:source:api`.
- `:data`: SQLDelight-backed repositories; depends on `:domain` and `:source:api`.
- `:core:archive`: archive/file support.
- `:i18n`: Moko multiplatform resources and generated Android resources.
- `:presentation:core`: shared Compose/Material components, not the complete Yōkai app.
- Yōkai `:app`: actual screen wiring, navigation, source runtime, services, preferences, reader and application setup.

## Safe integration order

1. Keep the upstream source pin unchanged and buildable as a recursive submodule checkout.
2. Extract and host Yōkai's build conventions and version catalogs in an isolated Gradle included build or equivalent, without overwriting Ryko's catalog.
3. Bring up the lowest-level modules in dependency order, beginning with core and source API, and prove each with compile tasks.
4. Integrate domain/data and preserve Yōkai SQLDelight schema/migrations.
5. Port the actual Yōkai app navigation and screen host into Ryko. The standalone Yōkai application module must not become Ryko's application module.
6. Resolve Android manifest providers, permissions, workers, services, file access and app startup explicitly.
7. Keep extension signature/trust and SAFE checks. In-process extension execution is not sandboxed.
8. Add a Reader-tab host and test library -> manga details -> chapter list -> reader -> progress/download flows.
9. Run full debug build and unit tests after each integration slice.

## Current verified state

- Source is pinned as a Git submodule; no Yōkai module is compiled into Ryko yet.
- Ryko CI workflow checks out submodules recursively.
- Build #613 for commit `9e240da1720fe1fc83920b9626888777c6f0d28a` passed APK assembly and unit tests.
- This audit intentionally changes no Gradle settings, dependencies, manifests, or runtime behavior.

## Important non-goals

- Do not depend on Yōkai's application module from Ryko.
- Do not launch a separately installed Yōkai app and claim it is embedded.
- Do not replace Yōkai's screens with a visual imitation.
- Do not remove trusted-source/signature checks or allow unverified/NSFW extensions by default.
