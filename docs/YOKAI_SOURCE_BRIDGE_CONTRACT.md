# Yōkai-to-Ryko source bridge contract

Pinned upstream: `null2264/yokai@46640b0967116ab5359e0f5d5803163e76fbed48`

This document defines the boundary between Yōkai's extension source API and Ryko's existing
`MangaExtensionSourceClient`. It is a contract for the next integration slice, not a claim that
extension APK code is currently loaded by Ryko.

## Upstream source operations

The pinned `:source:api` exposes suspend operations on `Source`:

- `getSearchManga(page, query, filters)`
- `getPopularManga(page)`
- `getLatestUpdates(page)`
- `getMangaDetails(manga)` / `getMangaUpdate(...)`
- `getChapterList(manga)`
- `getPageList(chapter)`

Prefer the suspend API. Do not build new integration on the deprecated RxJava methods.

## Mapping boundary

| Yōkai API model | Ryko bridge model | Required handling |
| --- | --- | --- |
| `Source.id: Long` | `MangaSourceEntity.sourceKey` and source ID | Preserve the numeric ID; qualify it with the extension package name. |
| `Source.name/lang` | `MangaSourceEntity.name/language` | Keep source identity stable across refreshes. |
| `SManga.url/title` | `ExtensionManga.url/title` | Treat URL as source-relative identity; reject blank URLs/titles. |
| `SManga.description` | `ExtensionManga.description` | Nullable upstream text becomes an empty string only at the bridge. |
| `SManga.thumbnail_url` | `ExtensionManga.coverUrl` | Preserve nullable image URL; do not synthesize one. |
| `SManga.author/artist` | `ExtensionManga.author/artist` | Preserve nulls. |
| `SManga.getGenres()` | `ExtensionManga.genres` | Normalize to a distinct list; retain source order. |
| `SManga.status` | `ExtensionManga.status` | Map known numeric constants explicitly; unknown values remain UNKNOWN. |
| `SChapter.url/name/chapter_number/scanlator/date_upload` | `ExtensionChapter` | Preserve source order separately from chapter number. |
| `Page.index/imageUrl/url` | `ExtensionPage` | Preserve page order; reject pages without a usable image URL at render time. |

## Identity and safety rules

1. A source identity is the pair `(extension package name, Source.id)`; never key a source by
   display name or language.
2. Re-check that the extension is installed, explicitly SAFE, enabled, non-NSFW, and associated
   with an enabled, trusted repository immediately before every runtime operation.
3. Match the loaded source's package and numeric ID to the persisted catalogue record.
4. Reject duplicate source identities and stale catalogue entries.
5. Do not execute staged APKs merely because metadata inspection succeeded. The APK signer must
   pass the trusted-repository signature check and Yōkai's own trust policy.
6. In-process extension code is not sandboxed. Do not describe it as isolated or safe from
   arbitrary code execution.
7. Never relax certificate validation, SAFE-only filtering, or explicit trust/revocation controls
   to make a source load.

## Runtime integration sequence

1. Build a pinned Yōkai runtime with its required class loader, API dependencies, and trust
   implementation; do not import the standalone Yōkai application module as an Android library.
2. Load only verified and trusted private extensions through the compatible Yōkai lifecycle.
3. Expose loaded `Source` objects through a runtime-owned source registry.
4. Implement `MangaExtensionSourceClient` using the suspend API and the mappings above.
5. Verify one SAFE source end-to-end: search -> details -> chapters -> pages.
6. Only then connect global search and the Reader navigation to the runtime.

## Current verified state

- Ryko's engine-neutral adapter and global-search orchestration exist.
- The adapter contract currently has no concrete Yōkai runtime implementation.
- CI run #615 compiled the pinned upstream `:source:api` target in Yōkai's own Gradle build.
- That CI run did not prove that Ryko can load an extension APK or call a source.


## Pinned source API compatibility contract

The pinned source API revision is `46640b0967116ab5359e0f5d5803163e76fbed48`.
Ryko currently accepts extension API versions `1.3` through `1.6` (inclusive), matching
the upstream loader's reviewed compatibility range. The check is centralized in
`YokaiSourceApiCompatibility` and is shared by both the pre-load gate and the per-operation
eligibility gate, so the two paths cannot silently drift apart.

The canonical source identity is validated as the tuple
`(packageName, numeric Source.id)`, encoded in Ryko as
`packageName:sourceId`. Display names and language strings are never identities.

This contract does not itself load extension classes. The compatible upstream API classpath
and concrete class loader remain separate required milestones.
