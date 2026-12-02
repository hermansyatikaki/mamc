package org.koitharu.kotatsu.mihon.builtin

import miku.moe.app.MangaSettingsManager

enum class MangaFilterKind { DROPDOWN, CHIPS_SINGLE, CHIPS_MULTI, TEXT, NUMBER }
enum class MangaFilterTarget { SORT, GENRE, TYPE, SEGMENTS }

data class MangaFilterOption(val id: String, val label: String, val segment: String = "")

data class MangaFilterSection(
    val key: String,
    val title: String,
    val kind: MangaFilterKind,
    val target: MangaFilterTarget,
    val options: List<MangaFilterOption> = emptyList(),
    val segmentPrefix: String = "",
    val genreOptions: Boolean = false,
)

object MangaFilterSpecs {

    private fun sortSec(vararg opts: Pair<String, String>) =
        MangaFilterSection("sort", "Urutkan", MangaFilterKind.DROPDOWN, MangaFilterTarget.SORT, opts.map { MangaFilterOption(it.first, it.second) })

    private fun segDrop(key: String, title: String, vararg opts: Pair<String, String>) =
        MangaFilterSection(key, title, MangaFilterKind.DROPDOWN, MangaFilterTarget.SEGMENTS, opts.map { MangaFilterOption(it.first, it.second, it.first) })

    private fun segChips(key: String, title: String, multi: Boolean, vararg opts: Pair<String, String>) =
        MangaFilterSection(key, title, if (multi) MangaFilterKind.CHIPS_MULTI else MangaFilterKind.CHIPS_SINGLE, MangaFilterTarget.SEGMENTS, opts.map { MangaFilterOption(it.first, it.second, it.first) })

    private fun typeSec(vararg opts: Pair<String, String>) =
        MangaFilterSection("type", "Type", MangaFilterKind.DROPDOWN, MangaFilterTarget.TYPE, opts.map { MangaFilterOption(it.first, it.second) })

    private fun typeSeg(vararg opts: Pair<String, String>) =
        MangaFilterSection("type", "Type", MangaFilterKind.DROPDOWN, MangaFilterTarget.SEGMENTS, opts.map { MangaFilterOption(it.first, it.second, it.first) })

    private fun statusDrop(vararg opts: Pair<String, String>) = segDrop("status", "Status", *opts)

    private fun genreSec(multi: Boolean) =
        MangaFilterSection("genre", "Genre", if (multi) MangaFilterKind.CHIPS_MULTI else MangaFilterKind.CHIPS_SINGLE, MangaFilterTarget.GENRE, genreOptions = true)

    private fun genreExcludeSec() =
        MangaFilterSection("genre_exclude", "Genre Dikecualikan", MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS, segmentPrefix = "genre_exclude:", genreOptions = true)

    private fun textSec(key: String, title: String, prefix: String) =
        MangaFilterSection(key, title, MangaFilterKind.TEXT, MangaFilterTarget.SEGMENTS, segmentPrefix = prefix)

    private fun slugLabel(slug: String): String =
        slug.split('-').joinToString(" ") { part -> part.replaceFirstChar { c -> c.uppercaseChar() } }

    private fun slugChips(key: String, title: String, prefix: String, slugs: List<String>) =
        MangaFilterSection(key, title, MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS,
            slugs.map { MangaFilterOption(prefix + it, slugLabel(it), prefix + it) })

    private val stdTypes = arrayOf("MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua")
    private val stdStatus = arrayOf("status:ongoing" to "Berjalan", "status:completed" to "Tamat", "status:hiatus" to "Hiatus")

    fun sections(sourceId: String): List<MangaFilterSection> {
        return when (sourceId) {
            MangaSettingsManager.MANGA_SOURCE_KOMIKCAST -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "bookmark" to "Most Bookmark", "rating" to "Rating", "newseries" to "New Series", "az" to "A-Z", "project" to "Project", "mirror" to "Miror", "updates_feed" to "Update Chapter", "ranking_daily" to "Ranking Harian", "completed" to "Completed Series"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat", "status:hiatus" to "Hiatus", "status:cancelled" to "Dibatalkan"),
                MangaFilterSection("type", "Format", MangaFilterKind.DROPDOWN, MangaFilterTarget.TYPE,
                    listOf(MangaFilterOption("MANGA", "Manga"), MangaFilterOption("MANHWA", "Manhwa"), MangaFilterOption("MANHUA", "Manhua"), MangaFilterOption("MANGATOON", "Mangatoon"))),
                segDrop("adaptation", "Adaptation", "anime:yes" to "Sudah Adaptasi Anime", "anime:no" to "Belum Adaptasi Anime"),
                genreSec(true),
                MangaFilterSection("minchapters", "Minimum Chapters", MangaFilterKind.NUMBER, MangaFilterTarget.SEGMENTS, segmentPrefix = "min:"),
            )
            MangaSettingsManager.MANGA_SOURCE_SHINIGAMI -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "new_manga" to "Seri Terbaru", "rating" to "Rating", "az" to "A-Z"),
                segDrop("order", "Arah Urutan", "order:desc" to "Menurun", "order:asc" to "Menaik"),
                statusDrop(*stdStatus),
                segDrop("format", "Format", "format:manga" to "Manga", "format:manhwa" to "Manhwa", "format:manhua" to "Manhua"),
                segDrop("srctype", "Sumber Garapan", "type:project" to "Project", "type:mirror" to "Mirror"),
                segDrop("subformat", "Subformat", "subformat:long-strip" to "Long Strip", "subformat:web-comic" to "Web Comic", "subformat:adaptation" to "Adaptasi", "subformat:full-color" to "Full Color"),
                segDrop("minimum", "Minimal Chapter", "min:10" to "10", "min:50" to "50", "min:100" to "100", "min:200" to "200"),
                segChips("theme", "Tema", true, "theme:aliens" to "Aliens", "theme:animals" to "Animals", "theme:cooking-2" to "Cooking", "theme:cultivation" to "Cultivation", "theme:delinquents" to "Delinquents", "theme:demons-2" to "Demons", "theme:ghosts" to "Ghosts", "theme:harem-2" to "Harem", "theme:loli" to "Loli", "theme:mafia" to "Mafia", "theme:magic-2" to "Magic", "theme:military" to "Military", "theme:monster-girls" to "Monster Girls", "theme:monsters" to "Monsters", "theme:office-workers" to "Office Workers", "theme:post-apocalyptic" to "Post-Apocalyptic", "theme:regression-2" to "Regression", "theme:reincarnation" to "Reincarnation", "theme:revenge-2" to "Revenge", "theme:shota" to "Shota"),
                genreSec(true),
                genreExcludeSec(),
                segDrop("year", "Tahun Rilis", *(2026 downTo 2019).map { "year:$it" to it.toString() }.toTypedArray()),
                textSec("author", "Penulis", "author:"),
                textSec("artist", "Ilustrator", "artist:"),
            )
            MangaSettingsManager.MANGA_SOURCE_DOUJINDESU -> listOf(
                sortSec("latest" to "Update Terbaru", "newest" to "Paling Baru", "rating" to "Rating", "oldest" to "Terlama", "title_asc" to "A-Z"),
                statusDrop("status:publishing" to "Berjalan", "status:completed" to "Selesai", "status:hiatus" to "Hiatus"),
                typeSec("MANGA" to "Manga", "MANHWA" to "Manhwa", "DOUJINSHI" to "Doujinshi"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_WESTMANGA -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "Added", "az" to "A-Z", "za" to "Z-A"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat", "status:hiatus" to "Hiatus"),
                segDrop("country", "Negara / Format", "country:JP" to "Manga (Jepang)", "country:KR" to "Manhwa (Korea)", "country:CN" to "Manhua (China)"),
                segDrop("color", "Warna", "color:colored" to "Berwarna", "color:uncolored" to "Hitam Putih"),
                segDrop("srctype", "Jenis Konten", "type:comic" to "Comic", "type:novel" to "Novel"),
                segChips("project", "Project", false, "project:true" to "Hanya Project"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_BACAKOMIK -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A"),
                statusDrop("status:Ongoing" to "Berjalan", "status:Completed" to "Tamat", "status:Hiatus" to "Hiatus"),
                segDrop("format", "Format", "format:1" to "Berwarna", "format:0" to "Hitam Putih"),
                typeSec(*stdTypes),
                genreSec(true),
                MangaFilterSection("rilis", "Tahun Rilis", MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS,
                    (2026 downTo 2015).map { MangaFilterOption("rilis:$it", it.toString(), "rilis:$it") }),
                textSec("pengarang", "Pengarang", "pengarang:"),
                textSec("ilustrator", "Ilustrator", "ilustrator:"),
            )
            MangaSettingsManager.MANGA_SOURCE_KOMIKINDO -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A"),
                statusDrop("status:Ongoing" to "Berjalan", "status:Completed" to "Tamat"),
                segDrop("format", "Format", "format:bw" to "Hitam Putih", "format:colorized" to "Berwarna"),
                typeSec(*stdTypes),
                genreSec(true),
                slugChips("demografis", "Demografis", "demografis:", listOf("josei", "seinen", "shoujo", "shounen")),
                slugChips("konten", "Konten", "konten:", listOf("ecchi", "erotica", "gore", "sexual-violence", "smut")),
                slugChips("tema", "Tema", "tema:", listOf("aliens", "animals", "cooking", "crossdressing", "delinquents", "demons", "ecchi", "genderswap", "ghosts", "gore", "gyaru", "harem", "incest", "loli", "mafia", "magic", "martial-arts", "military", "monster-girls", "monsters", "music", "ninja", "office-workers", "police", "post-apocalyptic", "reincarnation", "reverse-harem", "samurai", "school-life", "shota", "smut", "supernatural", "survival", "time-travel", "traditional-games", "vampires", "video-games", "villainess", "virtual-reality", "zombies")),
            )
            MangaSettingsManager.MANGA_SOURCE_IKIRU -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "az" to "A-Z", "added" to "Baru Ditambahkan", "project" to "Project", "rating" to "Rating", "manga" to "Manga", "manhwa" to "Manhwa", "manhua" to "Manhua", "mirror" to "Mirror", "ongoing" to "Ongoing", "completed" to "Completed"),
                segDrop("source", "Sumber", "source:project" to "Project", "source:mirror" to "Mirror"),
                statusDrop("status:ONGOING" to "Berjalan", "status:COMPLETED" to "Tamat"),
                typeSec(*stdTypes),
                MangaFilterSection("minchap", "Minimum Chapter", MangaFilterKind.NUMBER, MangaFilterTarget.SEGMENTS, segmentPrefix = "minchap:"),
                textSec("author", "Author", "author:"),
                textSec("artist", "Artist", "artist:"),
                genreSec(true),
                genreExcludeSec(),
            )
            MangaSettingsManager.MANGA_SOURCE_KOMIKU -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "rating" to "Rating", "newest" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
                segChips("minchapters", "Minimum Chapters", false, "minchapters:10" to "10+", "minchapters:25" to "25+", "minchapters:50" to "50+", "minchapters:100" to "100+", "minchapters:200" to "200+"),
            )
            MangaSettingsManager.MANGA_SOURCE_MANGASUSU -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_KOMIKU_ORG -> listOf(
                sortSec("latest" to "Chapter Terbaru", "title_latest" to "Komik Terbaru", "popularity" to "Terpopuler", "random" to "Acak", "ranking" to "Ranking", "trending" to "Trending", "project" to "Project", "oldest" to "Terlama", "az" to "A-Z", "za" to "Z-A", "ongoing" to "Ongoing", "completed" to "Tamat"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat"),
                typeSec(*stdTypes),
                MangaFilterSection("genre", "Genre 1", MangaFilterKind.CHIPS_SINGLE, MangaFilterTarget.GENRE, genreOptions = true),
                MangaFilterSection("genre2", "Genre 2", MangaFilterKind.CHIPS_SINGLE, MangaFilterTarget.SEGMENTS, segmentPrefix = "genre2:", genreOptions = true),
            )
            MangaSettingsManager.MANGA_SOURCE_COSMICSCANS -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "New Added", "az" to "A-Z", "za" to "Z-A", "project" to "Project"),
                statusDrop("status:Ongoing" to "Berjalan", "status:Completed" to "Tamat", "status:Hiatus" to "Hiatus", "status:Dropped" to "Dihentikan"),
                typeSeg("type:Manga" to "Manga", "type:Manhwa" to "Manhwa", "type:Manhua" to "Manhua", "type:Webtoon" to "Webtoon"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_KIRYUU_OFFICIAL -> listOf(
                sortSec("latest" to "Update", "popularity" to "Populer", "project" to "Project", "rating" to "Rating", "bookmarked" to "Bookmarked", "az" to "A-Z", "za" to "Z-A", "title" to "Judul", "ongoing" to "Ongoing", "completed" to "Completed", "hiatus" to "Hiatus"),
                segDrop("order", "Arah Urutan", "order:desc" to "Menurun", "order:asc" to "Menaik"),
                MangaFilterSection("status", "Status", MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS,
                    listOf("ongoing", "completed", "on-hiatus", "cancelled", "unknown").map { MangaFilterOption("status:$it", slugLabel(it), "status:$it") }),
                MangaFilterSection("type", "Type", MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS,
                    listOf("manga", "manhwa", "manhua", "mangatoon").map { MangaFilterOption("type:$it", slugLabel(it), "type:$it") }),
                genreSec(true),
                segDrop("genre_mode", "Mode Genre", "inclusion:AND" to "Harus Semua (AND)", "inclusion:OR" to "Salah Satu (OR)"),
                genreExcludeSec(),
                segDrop("exclude_mode", "Mode Pengecualian", "exclusion:AND" to "Harus Semua (AND)", "exclusion:OR" to "Salah Satu (OR)"),
                segChips("project", "Project", false, "project:1" to "Hanya Project Kiryuu"),
                textSec("author", "Penulis", "author:"),
                textSec("artist", "Ilustrator", "artist:"),
            )
            MangaSettingsManager.MANGA_SOURCE_NATSU -> listOf(
                sortSec("latest" to "Update", "popularity" to "Populer", "rating" to "Rating", "bookmarked" to "Bookmarked", "title" to "Z-A", "project" to "Project"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat", "status:unknown" to "Tidak Diketahui", "status:on-hiatus" to "Hiatus", "status:cancelled" to "Dibatalkan"),
                typeSec(*stdTypes),
                genreSec(true),
                genreExcludeSec(),
                segDrop("genre_mode", "Mode Genre", "inclusion:AND" to "Harus Semua (AND)", "inclusion:OR" to "Salah Satu (OR)"),
            )
            MangaSettingsManager.MANGA_SOURCE_AINZSCANSS -> listOf(
                sortSec("latest" to "Latest Update", "new" to "Baru Ditambahkan", "views" to "Top Views", "rate" to "Top Rate", "bookmark" to "Top Favorite", "az" to "A-Z", "za" to "Z-A", "ongoing" to "Ongoing", "completed" to "Completed", "hiatus" to "Hiatus", "oldest" to "Terlama", "all_latest" to "Semua Update"),
                segDrop("order", "Arah Urutan", "order:desc" to "Menurun", "order:asc" to "Menaik"),
                statusDrop("status:ONGOING" to "Berjalan", "status:COMPLETED" to "Tamat", "status:HIATUS" to "Hiatus"),
                typeSec(*stdTypes),
                segDrop("color", "Warna", "color:FULL_COLOR" to "Full Color", "color:BW" to "Hitam Putih"),
                segDrop("reading", "Format Baca", "reading:VERTICAL_SCROLL" to "Gulir Vertikal", "reading:PAGE" to "Halaman"),
                genreSec(false),
                textSec("author", "Penulis", "author:"),
                textSec("artist", "Ilustrator", "artist:"),
                textSec("publisher", "Penerbit", "publisher:"),
            )
            MangaSettingsManager.MANGA_SOURCE_CROTPEDIA -> listOf(
                sortSec("latest" to "Update", "popularity" to "Populer", "rating" to "Rating", "added" to "Latest Added", "az" to "A-Z", "za" to "Z-A"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat"),
                typeSec("MANGA" to "Manga", "MANHWA" to "Manhwa", "DOUJINSHI" to "Doujinshi", "IMAGE-SET" to "Image-set", "ONESHOT" to "One-shot"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_APKOMIK -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "added" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A", "project" to "Project"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_COMICASO -> listOf(
                sortSec("latest" to "Update", "new" to "New", "completed" to "Completed"),
                segDrop("collection", "Koleksi", "source:comicazen" to "Normal", "source:medusa" to "Dewasa"),
                typeSeg("type:manga" to "Manga", "type:manhwa" to "Manhwa", "type:manhua" to "Manhua", "type:oneshot" to "One Shot"),
                genreSec(false),
            )
            MangaSettingsManager.MANGA_SOURCE_KUMOPOI -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Terpopuler", "bookmarks" to "Bookmark Terbanyak", "chapters" to "Chapter Terbanyak", "year" to "Tahun Rilis", "az" to "A-Z", "za" to "Z-A", "oldest" to "Terlama"),
                statusDrop("status:ONGOING" to "Berlanjut", "status:END_SEASON" to "Akhir Season", "status:END" to "Tamat", "status:DROP" to "Drop"),
                typeSec(*stdTypes),
                genreSec(true),
                genreExcludeSec(),
                segDrop("year", "Tahun Rilis", *(2026 downTo 2020).map { "year:$it" to it.toString() }.toTypedArray()),
                segChips("minchapters", "Minimum Chapters", false, "minchapters:10" to "10+", "minchapters:25" to "25+", "minchapters:50" to "50+", "minchapters:100" to "100+", "minchapters:200" to "200+"),
                segChips("flag", "Lainnya", false, "flag:REKOMENDASI" to "Rekomendasi"),
            )
            MangaSettingsManager.MANGA_SOURCE_NGOMIK -> listOf(
                sortSec("latest" to "Update", "popularity" to "Popular", "added" to "Added", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSeg("type:manga" to "Manga", "type:manhwa" to "Manhwa", "type:manhua" to "Manhua", "type:comic" to "Comic", "type:novel" to "Novel"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_MGKOMIK -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer", "new" to "New Manga", "views" to "Most Views", "az" to "A-Z", "project" to "Project", "completed" to "Completed"),
                statusDrop("status:on-going" to "Berjalan", "status:end" to "Tamat", "status:on-hold" to "Hiatus"),
                MangaFilterSection("type", "Type", MangaFilterKind.CHIPS_MULTI, MangaFilterTarget.SEGMENTS,
                    listOf("manga", "manhwa", "manhua").map { MangaFilterOption("type:$it", slugLabel(it), "type:$it") }),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_KOMIKTAP -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Added", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_MANHWAINDO -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Added", "az" to "A-Z"),
                statusDrop("status:Ongoing" to "Berjalan", "status:Completed" to "Tamat", "status:Hiatus" to "Hiatus"),
                typeSec(*stdTypes, "COMIC" to "Comic", "NOVEL" to "Novel"),
                genreSec(true),
                textSec("title", "Judul", "title:"),
                textSec("author", "Penulis", "author:"),
                textSec("artist", "Artist", "artist:"),
            )
            MangaSettingsManager.MANGA_SOURCE_SOULSCANS -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Added", "rating" to "Rating", "bookmark" to "Bookmark", "az" to "A-Z", "za" to "Z-A", "project" to "Project"),
                statusDrop(*stdStatus),
                typeSeg("type:MANGA" to "Manga", "type:MANHWA" to "Manhwa", "type:MANHUA" to "Manhua"),
                segDrop("color", "Warna", "color:FULL_COLOR" to "Full Color", "color:BW" to "Hitam Putih"),
                segDrop("reading", "Format Baca", "reading:VERTICAL_SCROLL" to "Gulir Vertikal", "reading:PAGE" to "Halaman"),
                genreSec(false),
                textSec("author", "Penulis", "author:"),
                textSec("artist", "Ilustrator", "artist:"),
                textSec("publisher", "Penerbit", "publisher:"),
            )
            MangaSettingsManager.MANGA_SOURCE_ISEKAIKOMIK -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Added", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_LUVYAA -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Baru Ditambahkan", "project" to "Project", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSec(*stdTypes),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_MANHWALIST -> listOf(
                sortSec("latest" to "Terbaru", "catalog_popular" to "Populer", "catalog_latest" to "Update", "added" to "Added", "default" to "Default", "az" to "A-Z", "za" to "Z-A", "project" to "Project"),
                statusDrop("status:ongoing" to "Berjalan", "status:completed" to "Tamat", "status:hiatus" to "Hiatus"),
                typeSec("MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua"),
                genreSec(true),
            )
            MangaSettingsManager.MANGA_SOURCE_KLIKMANGA -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "trending" to "Trending", "catalog_latest" to "Latest", "added" to "Baru Ditambahkan", "az" to "A-Z", "rating" to "Rating", "completed" to "Tamat", "year2026" to "Komik 2026"),
                statusDrop("status:on-going" to "Berjalan", "status:end" to "Tamat", "status:on-hold" to "Hiatus", "status:canceled" to "Dibatalkan", "status:upcoming" to "Akan Datang"),
                typeSec("MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua"),
                genreSec(true),
                segDrop("op", "Kombinasi Genre", "op:1" to "Semua Genre Dipilih (AND)", "op:0" to "Salah Satu Genre (OR)"),
                segDrop("adult", "Konten Dewasa", "adult:0" to "Tanpa Konten Dewasa", "adult:1" to "Hanya Konten Dewasa"),
                textSec("author", "Pengarang", "author:"),
                textSec("artist", "Ilustrator", "artist:"),
                textSec("release", "Tahun Terbit", "release:"),
            )
            MangaSettingsManager.MANGA_SOURCE_SEKTEDOUJIN -> listOf(
                sortSec("latest" to "Terbaru", "popular" to "Populer", "added" to "Baru Ditambahkan", "az" to "A-Z", "za" to "Z-A"),
                statusDrop(*stdStatus),
                typeSeg("type:manga" to "Manga", "type:manhwa" to "Manhwa", "type:manhua" to "Manhua", "type:doujinshi" to "Doujinshi"),
                genreSec(true),
            )
            else -> listOf(
                sortSec("latest" to "Terbaru", "popularity" to "Populer"),
                genreSec(true),
            )
        }
    }

    fun buildSegments(sourceId: String, selections: Map<String, Set<String>>, texts: Map<String, String>): List<String> {
        val out = arrayListOf<String>()
        for (section in sections(sourceId)) {
            if (section.target != MangaFilterTarget.SEGMENTS) continue
            when (section.kind) {
                MangaFilterKind.TEXT, MangaFilterKind.NUMBER -> {
                    val raw = texts[section.key].orEmpty().trim()
                    if (raw.isNotEmpty()) {
                        val value = if (section.kind == MangaFilterKind.NUMBER) raw.filter { it.isDigit() }
                            else if (sourceId == MangaSettingsManager.MANGA_SOURCE_IKIRU) raw.replace('|', ' ').trim() else raw
                        if (value.isNotEmpty()) out.add(section.segmentPrefix + value)
                    }
                }
                else -> {
                    val selected = selections[section.key].orEmpty()
                    if (section.genreOptions) {
                        for (id in selected) out.add(section.segmentPrefix + id)
                    } else {
                        for (option in section.options) if (selected.contains(option.id)) out.add(option.segment)
                    }
                }
            }
        }
        return out
    }
}
