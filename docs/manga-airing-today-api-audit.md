# Ryko Manga Airing Today — API audit (Phase 1)

## Scope

- Popular manga selected from the existing AniList Manga feed.
- Chapter records from every language returned by MangaDex.
- Safe content rating only.
- No changes to the Anime Airing Today schedule or Home UI in this phase.

## Existing app findings

The current `HomeTab.kt` already:
- switches between Anime and Manga using `MediaKind`;
- retrieves popular Manga metadata from AniList GraphQL;
- uses the shared OkHttp client through `appGraph.networkHelper.client`;
- caches home feeds for five minutes and has loading skeletons.

The existing AniList query's Manga `trending` list is therefore the natural popularity source. AniList does not provide a dependable manga chapter release schedule, so its anime `airingSchedules` field must not be reused for manga.

## API responsibilities

### AniList GraphQL

Endpoint: `POST https://graphql.anilist.co`

Use `Page.media(type: MANGA, sort: POPULARITY_DESC, isAdult: false)` for the popular-title list and title/cover metadata. AniList IDs are not MangaDex IDs; a separate mapping is required.

### MangaDex REST

Title lookup: `GET https://api.mangadex.org/manga`

- Search using the AniList title.
- Inspect main and alternate titles.
- Automatically accept only normalized exact title matches.
- Do not silently select a fuzzy or ambiguous result.
- Request only `contentRating[]=safe`.

Chapter feed: `GET /manga/{id}/feed`

- Omit `translatedLanguage[]` to retain all available languages.
- Use `contentRating[]=safe`.
- Sort by `readableAt` descending.
- Keep `readableAt`, `publishAt`, and `createdAt` separate.
- `createdAt` means the chapter record was uploaded; it is not proof of the original publication time.
- Preserve language and scanlation-group metadata.

MangaDex requires attribution. If a future reader integration displays chapter content, attribution to the relevant scanlation group is also required. Re-check the current MangaDex API acceptable-use policy before shipping that reader integration.

## Implemented in Phase 1

`MangaDexReleaseApi.kt` adds a read-only adapter with:
- safe-only title search;
- exact normalized main/alternate-title matching;
- all-language chapter feed retrieval;
- rate-limit retry handling;
- distinct reader-facing, publication and upload timestamps;
- scanlation-group and language metadata.

It is intentionally not wired into the Home UI yet. This keeps the current screen stable while the next phase adds persistent AniList-to-MangaDex mappings and scheduled refresh.

## Known limitations

1. AniList popularity and MangaDex availability are different datasets. Some popular titles will have no MangaDex match.
2. Exact title matching deliberately misses some legitimate matches where titles are translated or transliterated differently. Those need a verified alias/mapping, not an unsafe fuzzy guess.
3. MangaDex timestamps describe its chapter records and availability. They do not establish an official publisher release time.
4. MangaDex is a community chapter source, not a complete index of official publisher releases.
5. A chapter feed is per MangaDex manga ID. The next phase should cache verified ID mappings and avoid one request per title on every Home refresh.

## Validation status

- Source/API shape reviewed against current AniList and MangaDex API documentation.
- Kotlin adapter added; GitHub Actions build is the compile validation gate.
- Live API response validation and coverage sampling remain a separate next step; a successful compile does not prove live API availability or matching coverage.
