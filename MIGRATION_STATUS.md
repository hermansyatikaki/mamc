# Miku Moe Yomira v3

Base: Yomira, GPLv3. Application ID: moe.miku.app.
All prior v2 patches and the successful CI SDK/JDK setup are retained.

## Changes
- Original BrowseSourceScreen listing IDs and MangaFilterSpecs restored across built-in manga sources. Native listing picker has a unified list; genre and filter options are passed to the original parser with stable identifiers.
- Built-in source icons use explicit drawable resources rather than relying on the extension package manager. All 29 icon resources included; Kuromanga remains hidden in Explore.
- Cover requests use original per-source image headers and the existing Coil/Yomira network pipeline. The original fallback policy is retained for eligible image requests.
- Preserve raw source chapter dates; convert date formats and relative values to native timestamps. No duplicate #number line for built-in chapters. Missing source dates remain missing.
- Preserve special listing/filter constraints from the original Browse controller, including Manhwa List genre route, VoraToon special listings, Komiku and Komiku Org special listings, and Manhwa Indo project/type routes.
- Restore persistent VoraToon action configuration and legacy domain-selection rules; Comicaso fallback domain implementation remains in place.
- KumoPoi session-required reader errors use the existing native user browser resolver and shared cookie store. This is not the original invisible WebView flow.
- Preserve stable chapter IDs and store available public chapter URLs as native JSON metadata.
- Remove global Novel search chips and change onboarding copy.
- Owner profile icon; Telegram Channel keeps Telegram icon. Remove separate Upstream button. GPL license and required notices remain in the project.
- Native reader/database, existing Favorite/History backup implementation and unsigned build workflow retained.

## Parser source audit
Static comparison ignores original crash logging and comments. Changes in the four source classes carrying raw chapter dates and KumoPoi's session URL helper are intentional. Native adapters and support classes differ from the original application. The old Android application-specific networking, automatic WebView flow, saved-body cache, and UI are not identical to Yomira.

- KomikcastClient: Modified adapter-relevant code; see diff
- Shinigami: Modified adapter-relevant code; see diff
- DoujinDesu: Modified adapter-relevant code; see diff
- Westmanga: Original parser tokens retained (apart from removed legacy logging/comments)
- BacaKomik: Original parser tokens retained (apart from removed legacy logging/comments)
- KomikIndo: Original parser tokens retained (apart from removed legacy logging/comments)
- Ikiru: Original parser tokens retained (apart from removed legacy logging/comments)
- Komiku: Original parser tokens retained (apart from removed legacy logging/comments)
- Mangasusu: Original parser tokens retained (apart from removed legacy logging/comments)
- KomikuOrg: Original parser tokens retained (apart from removed legacy logging/comments)
- CosmicScans: Original parser tokens retained (apart from removed legacy logging/comments)
- KiryuuOfficial: Original parser tokens retained (apart from removed legacy logging/comments)
- Natsu: Original parser tokens retained (apart from removed legacy logging/comments)
- Ainzscanss: Modified adapter-relevant code; see diff
- Crotpedia: Original parser tokens retained (apart from removed legacy logging/comments)
- Apkomik: Original parser tokens retained (apart from removed legacy logging/comments)
- Comicaso: Original parser tokens retained (apart from removed legacy logging/comments)
- KumoPoi: Modified adapter-relevant code; see diff
- Ngomik: Original parser tokens retained (apart from removed legacy logging/comments)
- Mgkomik: Original parser tokens retained (apart from removed legacy logging/comments)
- KomikTap: Original parser tokens retained (apart from removed legacy logging/comments)
- ManhwaIndo: Original parser tokens retained (apart from removed legacy logging/comments)
- SoulScans: Original parser tokens retained (apart from removed legacy logging/comments)
- Kuromanga: Original parser tokens retained (apart from removed legacy logging/comments)
- IsekaiKomik: Original parser tokens retained (apart from removed legacy logging/comments)
- Luvyaa: Original parser tokens retained (apart from removed legacy logging/comments)
- SekteDoujin: Original parser tokens retained (apart from removed legacy logging/comments)
- KlikManga: Original parser tokens retained (apart from removed legacy logging/comments)
- ManhwaList: Original parser tokens retained (apart from removed legacy logging/comments)
- NatsuIdClient: Original parser tokens retained (apart from removed legacy logging/comments)

## Validation limits
All 29 source icon mappings and 750 XML files were checked. ZIP integrity and git diff whitespace were checked. No local Gradle build, device run, end-to-end live endpoint check, cookie/session runtime test, or backup roundtrip was performed for this version. Some filters and source URLs still depend on website responses and legacy fallback data; exact web URLs for every chapter are not guaranteed. The source code comparison does not establish runtime parity.
