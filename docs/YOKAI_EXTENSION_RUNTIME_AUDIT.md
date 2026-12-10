# Yōkai extension runtime audit

Pinned upstream: `null2264/yokai@46640b0967116ab5359e0f5d5803163e76fbed48`

This audit records the actual extension-loading path in the pinned upstream. It is an implementation
map, not a claim that Ryko currently loads extension code.

## Confirmed upstream runtime path

1. `ExtensionManager` initializes by calling `ExtensionLoader.loadExtensions(context)`.
2. `ExtensionLoader` discovers both Android-installed extension packages and private extension
   archives stored under `filesDir/exts/<package>.ext`.
3. It validates extension feature metadata, extension API compatibility (1.3 through 1.6),
   signer fingerprints, and the `TrustExtension` decision before loading classes.
4. It rejects NSFW extensions when the preference disallows them.
5. It creates a `ChildFirstPathClassLoader` for the extension APK and instantiates the declared
   source class (or `SourceFactory`).
6. `ExtensionManager.installedExtensionsFlow` publishes loaded source objects.
7. `SourceManager` observes that flow and exposes catalogue/HTTP sources to the rest of Yōkai.

The source runtime is therefore more than parsing APK metadata. A loaded source is an executable
object whose constructor and later operations can run code inside the host process.

## Trust model that must remain intact

- A missing signer fingerprint is a hard rejection.
- The package signer must be trusted by a repository or explicitly trusted for that package,
  version and signer.
- Extension API compatibility is checked before class loading.
- SAFE-only policy must be applied before class loading and rechecked before every source call.
- Revoking a repository or extension trust must prevent future loads and source operations.
- Do not load the staged APK just because `ExtensionApkVerifier` accepted its metadata.
- Do not describe a class-loader boundary as a security sandbox. In-process extension code can
  access host-process capabilities granted to Ryko.

## Ryko integration gaps

| Required upstream capability | Current Ryko state |
| --- | --- |
| Discover installed or private extension archives | Ryko scans installed package metadata; staged downloads remain `.apk` files. |
| Private archive install at `filesDir/exts/<package>.ext` | Not implemented. |
| Extension API compatibility and model classes | Pinned upstream API compiles in its own Gradle build; not yet hosted in Ryko. |
| Upstream signer/trust interactor | Ryko verifies repository fingerprints for catalogue APK preparation, but has not ported Yōkai's runtime trust interactor. |
| Child-first extension class loader | Not integrated. |
| Extension class / SourceFactory instantiation | Not integrated. |
| Loaded source registry | Not integrated. |
| Concrete `MangaExtensionSourceClient` | Interface and adapter exist; no implementation is connected. |
| Reader UI and Yōkai navigation | Reader tab is still a placeholder. |

## Required implementation order

1. Create an isolated runtime module for the pinned upstream API/model and loader dependencies.
   Keep Yōkai's Koin/Injekt container separate from Ryko's Hilt graph.
2. Implement a private archive store using the upstream `.ext` convention. Validate package name,
   API version, SAFE catalogue state, signer and trust before promoting an APK into that store.
3. Port the upstream trust decision and class-loading path without relaxing any checks. Do not
   expose a generic "load arbitrary APK" method.
4. Publish loaded source handles through a runtime-owned registry keyed by
   `(packageName, sourceId)`.
5. Implement `MangaExtensionSourceClient` using the upstream suspend API.
6. Test one explicitly SAFE extension through search -> details -> chapters -> pages, including
   trust revocation and uninstall/update cases.
7. Only after that end-to-end test passes, connect the Reader tab and adapt Yōkai's real screens.

## Important limitation

The pinned upstream loader runs extension code in Ryko's process. That is an inherent trust
boundary, not a sandbox. If Ryko cannot preserve trusted signer verification, explicit SAFE
catalogue policy, revocation and user consent, the extension runtime must remain disabled rather
than silently weakening those controls.
