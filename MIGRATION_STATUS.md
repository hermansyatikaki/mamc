# Miku Moe migration v2

Base: Yomira (GPLv3, upstream attribution retained). Android application ID: moe.miku.app.

- All 29 legacy manga parser implementations included, 28 visible; Kuromanga hidden from browsing.
- BuiltinSourceRegistry registers sources directly through the native Yomira repository adapter, without installing extension APKs. External stores and scheduled extension updates disabled. Novel browsing disabled.
- Legacy favorite AES/JS and history JSON import/export use native Room DAOs, stable source/manga/chapter identity, and tracking-enabled Miku Moe category. Imported historical chapter/day records are retained in a local archive; the native reader uses its own resume model.
- Existing native backups remain available. Reader, database schema, rendering and update engine remain Yomira-based. Anime not migrated.
- Source icon resources included. Debug and unsigned Release GitHub Actions preserved.

Validation: XML parsing and ZIP integrity checks. No Gradle build, device test, live endpoint verification or backup roundtrip test performed. Public manga/chapter web links use source-dependent fallback URLs; some are not exact chapter links. Remaining upstream compatibility classes and license notices retained. Legacy backup metadata is limited to fields representable by the native model; test with copies of real backups before replacing existing data.
