# Yōkai integration

## Source pin

Ryko tracks the upstream Yōkai source as a Git submodule at `vendor/Yokai`.

- Repository: https://github.com/null2264/yokai
- Pinned commit: `46640b0967116ab5359e0f5d5803163e76fbed48`
- License: Apache-2.0
- Upstream app minimum Android version: Android 8.0
- Upstream modules: `:core:archive`, `:core:main`, `:data`, `:domain`, `:i18n`, `:presentation:core`, and `:source:api`

The pin is intentional: builds must use the same reviewed source revision until Ryko explicitly updates it.

## Current integration boundary

This commit only vendors the upstream source. It does **not** yet compile Yōkai into Ryko or expose Yōkai screens at runtime.

Yōkai's root Gradle project and app are not a drop-in Android library:
- Yōkai has its own settings, version catalogs, buildSrc convention plugins, and Gradle wrapper.
- Its `:app` is an Android application module with its own application ID, manifest, activity/navigation stack, and app-specific services.
- Its reusable modules span Kotlin Multiplatform, Koin/Injekt, SQLDelight, RxJava, OkHttp, and Compose/legacy Android UI dependencies.
- Ryko already has its own Android application module, Gradle 9.7 wrapper, AGP/Kotlin toolchain, Hilt setup, Room database, and Compose navigation.

Therefore Ryko must host Yōkai's reusable modules and adapt the app-level entry points; it must not try to depend on Yōkai's `:app` as a library or launch a second app inside a Compose tab.

## Integration sequence

1. Keep the upstream revision pinned and preserve its Apache-2.0 notices.
2. Map Yōkai's module and dependency graph against Ryko's toolchain; resolve plugin and dependency conflicts without changing Ryko's existing app navigation.
3. Integrate the reusable data/domain/source/reader modules and their required services.
4. Adapt Yōkai's navigation and UI entry point so the Reader tab hosts the original Yōkai experience inside Ryko.
5. Add a compatibility layer for Ryko theme, app lifecycle, storage, and AniList metadata without replacing Yōkai's reader/database behavior prematurely.
6. Keep extension signature/trust and SAFE checks. Extension code loaded in-process is not sandboxed; do not weaken verification.
7. Run the Android debug build and tests before treating the integration as usable.

## Build behavior

The current CI already checks out submodules recursively. The new source pin does not change Gradle settings or app dependencies, so this source-vendoring step should not alter the APK build.


## Isolated upstream app-module compile spike

Pinned upstream Yōkai commit: `46640b0967116ab5359e0f5d5803163e76fbed48`.

CI now compiles both `:source:api:compileDebugKotlinAndroid` and `:app:compileDevDebugKotlin` in the upstream repository's own Gradle build. The isolated app-module compile passed in Ryko Actions run #627 (commit `459f3d97d1d7c079d15124908666e8eefd5e8d82`). Ryko's own Android debug build and unit tests also passed in that run.

This proves the pinned upstream application module and its dependency graph can be compiled in CI; it does **not** make the module consumable as an Android library or embed its UI in Ryko. The upstream `:app` applies `yokai.android.application`, declares application ID `eu.kanade.tachiyomi`, and depends on Yōkai's app-wide modules and infrastructure. It must not be added as an `implementation(project(":app"))` dependency of Ryko.

### Consequence for the integration path

The next viable step is a purpose-built Android library/runtime boundary extracted from the upstream extension-loading path, with explicit dependencies and adapters for trust, preferences, and source lifecycle. Keep the upstream application module as a CI reference/build target only. Do not copy the loader alone, weaken signature/SAFE checks, or mark an extension source active until a real source instance has loaded successfully.


## Shared source API compatibility gate

The integration branch now uses one compatibility helper for both extension loading and
source operations. It pins the upstream revision, accepts only API versions 1.3–1.6, and
requires the package-qualified numeric source identity to match the persisted catalogue
fields. This prevents the pre-load and post-load gates from drifting to different rules.

This is still a policy/compatibility layer, not a concrete extension class loader or a
claim that Yōkai sources are currently executable inside Ryko.
