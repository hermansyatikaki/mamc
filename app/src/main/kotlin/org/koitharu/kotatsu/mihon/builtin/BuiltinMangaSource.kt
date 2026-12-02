package org.koitharu.kotatsu.mihon.builtin

import android.net.Uri
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Calendar
import miku.moe.app.KomikcastClient
import miku.moe.app.MangaChapter
import miku.moe.app.MangaHttpClient
import miku.moe.app.MangaImageLoader
import miku.moe.app.MangaPost
import miku.moe.app.MangaRequestScope
import miku.moe.app.MangaSettingsManager
import miku.moe.app.MangaSourceFactory
import miku.moe.app.MangaSourceImageStrategy
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.koitharu.kotatsu.core.model.ContentWarning
import org.koitharu.kotatsu.mihon.model.MihonLoadResult
import org.koitharu.kotatsu.mihon.compat.KotoInjektBridge
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.security.MessageDigest
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BuiltinSourceRegistry @Inject constructor(private val bridge: KotoInjektBridge, @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context) {
    private val sources by lazy {
        bridge.initialize()
        MangaSettingsManager.initialize(context)
        MangaHttpClient.configure(Injekt.get<NetworkHelper>())
        (MangaSourceFactory.allSourceIds().toList() + "kuromanga").distinct().map(::BuiltinMangaSource)
    }
    fun results(): List<MihonLoadResult.Success> = sources.map { source ->
        MihonLoadResult.Success(
            pkgName = "moe.miku.app.source." + source.legacyId,
            appName = source.name,
            versionCode = 1L, versionName = "1", libVersion = 1.5,
            lang = source.lang, contentWarning = if (source.legacyId in setOf("doujindesu","crotpedia","sektedoujin")) ContentWarning.NSFW else ContentWarning.MIXED,
            sources = listOf(source), isShared = false,
        )
    }
    fun find(legacyId: String): BuiltinMangaSource? = sources.firstOrNull { it.legacyId == legacyId }
    fun find(id: Long): BuiltinMangaSource? = sources.firstOrNull { it.id == id }
}

class BuiltinMangaSource(val legacyId: String) : HttpSource() {
    private val parser by lazy { MangaSourceFactory.createBySourceId(legacyId) }
    override val name = MangaSourceFactory.labelForSourceId(legacyId)
    override val lang = "id"
    override val baseUrl get() = MangaSettingsManager.getSourceDomain(legacyId)
    override val id = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(("miku:source:" + legacyId).toByteArray())).long and Long.MAX_VALUE
    override val supportsLatest = true
    override val supportsRelatedMangas = false
    val listings = (LegacyBrowseSpecs.sortOptions(legacyId) + MangaFilterSpecs.sections(legacyId)
        .filter { it.target == MangaFilterTarget.SORT }.flatMap { it.options }.map { it.id to it.label })
        .distinctBy { it.first }
    val latestIndex = 0
    fun listingFilters() = FilterList(ListingFilter(listings))
    val popularIndex = listings.indexOfFirst { it.first in setOf("popular","popularity","catalog_popular","views") }.takeIf { it >= 0 } ?: 0
    private val filterSections = MangaFilterSpecs.sections(legacyId).filter { it.target != MangaFilterTarget.SORT }
    private val genreLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var genreCache: List<KomikcastClient.GenreItem>? = null
    private var genreExpires = 0L
    private val fallbackGenres by lazy { LegacyBrowseSpecs.fallbackGenres(legacyId) }
    suspend fun genres(): List<KomikcastClient.GenreItem> = genreLock.withLock {
        genreCache?.takeIf { System.currentTimeMillis() < genreExpires }?.let { return@withLock it }
        if (legacyId == "comicaso") return@withLock fallbackGenres.distinctBy { it.value }.sortedBy { it.title.lowercase(Locale.ROOT) }
        val live = try {
            kotlinx.coroutines.withTimeout(12000) { request<ArrayList<KomikcastClient.GenreItem>> { parser.genres(it) }.first }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val valid = live.filter { it.title.isNotBlank() && it.value.isNotBlank() && !it.value.startsWith("type:") && !it.value.startsWith("status:") }
        val result = (if (valid.isNotEmpty()) valid else fallbackGenres).distinctBy { it.value }.sortedBy { it.title.lowercase(Locale.ROOT) }
        genreCache = result
        genreExpires = System.currentTimeMillis() + if (valid.isNotEmpty()) 3600000L else 60000L
        result
    }
    class ListingFilter(val entries: List<Pair<String,String>>) : Filter.Select<String>("Sort", entries.map { it.second }.toTypedArray(), -1)
    class OptionFilter(val section: MangaFilterSection,val choices: List<MangaFilterOption>) :
        Filter.Select<String>(section.title, (listOf("Semua") + choices.map { it.label }).toTypedArray())
    class ChoiceFilter(val section: MangaFilterSection,val option: MangaFilterOption) : Filter.CheckBox(option.label)
    class MultiFilter(val section: MangaFilterSection,choices: List<MangaFilterOption>) :
        Filter.Group<ChoiceFilter>(section.title,choices.map { ChoiceFilter(section,it) })
    class TextFilter(val section: MangaFilterSection) : Filter.Text(section.title)
    fun listingIndex(filters: FilterList, defaultIndex: Int): Int =
        filters.filterIsInstance<ListingFilter>().firstOrNull()?.state?.takeIf { it in listings.indices } ?: defaultIndex
    fun filtersWithGenres(genres: List<KomikcastClient.GenreItem>): FilterList {
        val sections = filterSections.toMutableList()
        if (sections.none { it.key == "type" || it.key == "format" || it.key == "country" }) {
            val options = LegacyBrowseSpecs.typeFilters(legacyId).filter { it.first.isNotBlank() && !it.first.equals("NOVEL",true) }
            sections.add(0,MangaFilterSection("type","Type",MangaFilterKind.DROPDOWN,MangaFilterTarget.TYPE,options.map { MangaFilterOption(it.first,it.second) }))
        }
        return FilterList(buildList<Filter<*>> {
            add(ListingFilter(listings))
            for (section in sections) {
                val choices = (if (section.genreOptions) genres.map { MangaFilterOption(it.value,it.title,section.segmentPrefix+it.value) } else section.options)
                    .filterNot { it.id.equals("NOVEL",true) || it.id.equals("type:novel",true) }
                when (section.kind) {
                    MangaFilterKind.TEXT, MangaFilterKind.NUMBER -> add(TextFilter(section))
                    MangaFilterKind.CHIPS_MULTI -> if (choices.isNotEmpty()) add(MultiFilter(section,choices))
                    else -> if (choices.isNotEmpty()) add(OptionFilter(section,choices))
                }
            }
        })
    }
    override fun getFilterList() = filtersWithGenres(genreCache ?: fallbackGenres)
    suspend fun loadFilters(): FilterList = filtersWithGenres(genres())

    private data class FilterRequest(val segments: String, val localType: String)
    private fun buildRequest(filters: FilterList, query: String, extraGenres: List<String>): FilterRequest {
        val selections = linkedMapOf<String,Set<String>>()
        val texts = linkedMapOf<String,String>()
        var localType = ""
        val parts = linkedSetOf<String>()
        val selectedType = linkedSetOf<String>()
        fun collect(section: MangaFilterSection, values: List<MangaFilterOption>) {
            selections[section.key] = values.map { it.id }.toSet()
            when (section.target) {
                MangaFilterTarget.GENRE -> parts.addAll(values.map { it.id })
                MangaFilterTarget.TYPE -> selectedType.addAll(values.map { it.id })
                MangaFilterTarget.SEGMENTS -> Unit
                else -> Unit
            }
        }
        filters.forEach { filter ->
            when (filter) {
                is OptionFilter -> collect(filter.section,listOfNotNull(filter.choices.getOrNull(filter.state-1)))
                is MultiFilter -> collect(filter.section,filter.state.filter { it.state }.map { it.option })
                is TextFilter -> texts[filter.section.key] = filter.state
                else -> Unit
            }
        }
        parts.addAll(extraGenres)
        val supportsCombinedSearch = legacyId in setOf("ikiru","klikmanga","manhwalist","mgkomik")
        if (query.isNotBlank() && !supportsCombinedSearch) return FilterRequest("","")
        selectedType.firstOrNull()?.let { raw ->
            val type = raw.lowercase(Locale.ROOT).replace("oneshot","one-shot")
            when (legacyId) {
                "klikmanga","ngomik","comicaso","westmanga","bacakomik","mgkomik" -> localType=type
                "kumopoi" -> { parts.add("type:"+type); localType=type }
                "shinigami" -> parts.add("format:"+type)
                else -> parts.add("type:"+type)
            }
        }
        parts.addAll(MangaFilterSpecs.buildSegments(legacyId,selections,texts))
        return FilterRequest(parts.filter { it.isNotBlank() }.joinToString("|"),localType)
    }
    private suspend fun <T> request(call: (KomikcastClient.Result<T>) -> Unit): Pair<T,Boolean> =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { continuation ->
                val scope = MangaRequestScope()
                continuation.invokeOnCancellation { scope.cancel() }
                scope.run {
                    try {
                        call(object : KomikcastClient.Result<T> {
                            override fun onSuccess(data: T, hasNext: Boolean) {
                                if (continuation.isActive) continuation.resume(data to hasNext)
                            }
                            override fun onError(message: String?) {
                                val error = message.orEmpty()
                                if (continuation.isActive) continuation.resumeWithException(IOException(
                                    if (error.contains("cloudflare", true)) "Cloudflare bypass failed: " + error else error
                                ))
                            }
                        })
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            }
        }
    private suspend fun list(page: Int, sort: String, query: String, genre: String, localType: String = ""): MangasPage {
        val (items,next) = request<ArrayList<MangaPost>> { parser.list(page,sort,query,genre,it) }
        val visible = items.filter { it.slug.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.slug }
        val filtered = if (localType.isEmpty()) visible else visible.filter { post ->
            val type = post.getTypeLabel()
            if (type.isNotBlank()) type.equals(localType,true)
            else try {
                request<MangaPost> { parser.detail(post.slug,it) }.first.getTypeLabel().equals(localType,true)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
        }
        return MangasPage(filtered.map { it.toSourceManga() },next)
    }
    override suspend fun getPopularManga(page: Int) = list(page,listings[popularIndex].first,"","")
    override suspend fun getLatestUpdates(page: Int) = list(page,listings[latestIndex].first,"","")
    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        browse(page,query,filters,latestIndex,emptyList())
    suspend fun browse(page: Int, query: String, filters: FilterList, defaultIndex: Int, extraGenres: List<String>): MangasPage {
        val selectedSort = listings[listingIndex(filters,defaultIndex)].first
        val request = buildRequest(filters,query,extraGenres)
        val filtered = request.segments.isNotBlank() || request.localType.isNotBlank()
        val special = (legacyId == "komikcast" && selectedSort in setOf("updates_feed","ranking_daily")) ||
            (legacyId == "komiku_org" && selectedSort in setOf("ranking","trending","project")) ||
            (legacyId == "komiku" && selectedSort in setOf("trending_today","recommendations")) ||
            (legacyId == "manhwaindo" && selectedSort == "project")
        val completedConflict = legacyId == "komikcast" && selectedSort == "completed" &&
            request.segments.split('|').any { it.startsWith("status:") && it != "status:completed" }
        val sort = if ((special && filtered) || completedConflict) "latest" else selectedSort
        val parts = request.segments.split('|').filter { it.isNotBlank() }.toMutableList()
        if (legacyId == "manhwaindo" && !filtered) {
            if (sort in setOf("manga","manhwa","manhua")) parts.add("type:"+sort)
            if (sort == "completed") parts.add("status:Completed")
        }
        return list(page,sort,query,parts.distinct().joinToString("|"),request.localType)
    }
    fun coverHeaders(url: String): okhttp3.Headers =
        MangaSourceImageStrategy.headersFor(url,legacyId,MangaImageLoader.referer(url))

    fun allowDirectCoverRetry(url: String): Boolean =
        MangaSourceImageStrategy.shouldRetryWithDirectHeaders(url,legacyId,false)
    override suspend fun getMangaDetails(manga: SManga): SManga =
        request<MangaPost> { parser.detail(manga.url,it) }.first.toSourceManga().apply { url = manga.url; initialized = true }
    override suspend fun getChapterList(manga: SManga): List<SChapter> =
        request<ArrayList<MangaChapter>> { parser.chapters(manga.url,it) }.first
            .distinctBy { it.index }.sortedByDescending { it.index }.map { chapter ->
                SChapter.create().apply {
                    url = chapterKey(manga.url,chapter.index)
                    name = chapter.title
                    chapter_number = chapter.index
                    date_upload = chapterTimestamp(chapter.rawDate.takeIf { !it.isNullOrBlank() } ?: chapter.date)
                    val publicUrl = when {
                        legacyId == "kumopoi" -> miku.moe.app.KumoPoi.chapterSessionUrl(manga.url,chapter)
                        chapter.slug != manga.url && !chapter.slug.startsWith("/api") &&
                            (chapter.slug.startsWith("https://") || chapter.slug.startsWith("http://") || chapter.slug.startsWith("/")) ->
                            baseUrl.toHttpUrlOrNull()?.resolve(chapter.slug)?.toString().orEmpty()
                        else -> ""
                    }
                    if (publicUrl.isNotBlank()) memo = JsonObject(mapOf("miku_public_url" to JsonPrimitive(publicUrl)))
                }
            }
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug,index) = parseChapterKey(chapter.url)
        if (legacyId == "kumopoi") {
            val sessionUrl = "https://beta.kumopoi.com/api/reader/challenge"
            val cookieUrl = requireNotNull(sessionUrl.toHttpUrlOrNull())
            val hasSession = miku.moe.app.CloudflareHelper.cookieJar().loadForRequest(cookieUrl).any { it.name == "aesir_dvc" && it.value.isNotBlank() }
            if (!hasSession) {
                val readerUrl = chapter.publicChapterUrl().takeIf { it.startsWith("https://beta.kumopoi.com/comic/") && it.contains("/chapter/") }
                    ?: request<ArrayList<MangaChapter>> { parser.chapters(slug,it) }.first
                        .firstOrNull { kotlin.math.abs(it.index-index) < 0.0001f }
                        ?.let { miku.moe.app.KumoPoi.chapterSessionUrl(slug,it) }
                if (!readerUrl.isNullOrBlank()) {
                    throw org.koitharu.kotatsu.core.exceptions.InteractiveActionRequiredException(
                        source = org.koitharu.kotatsu.core.model.MangaSource("MIHON_" + id),
                        url = readerUrl,
                        userAgent = miku.moe.app.CloudflareHelper.userAgentForHost("beta.kumopoi.com"),
                        successCookieUrl = sessionUrl,
                        successCookieName = "aesir_dvc",
                    )
                }
            }
        }
        val images = request<ArrayList<String>> { parser.pages(slug,index,it) }.first
        return images.map { MangaSourceImageStrategy.resolveImageUrl(it,legacyId) }.filter { it.startsWith("https://") || it.startsWith("http://") }
            .mapIndexed { i,image -> Page(i, MangaImageLoader.referer(image) ?: getMangaUrl(SManga.create().apply { url=slug }), image) }
    }
    override fun getMangaUrl(manga: SManga): String {
        val slug = manga.url
        if (slug.startsWith("https://") || slug.startsWith("http://")) return slug
        if (slug.startsWith("/")) return baseUrl + slug
        val path = when (legacyId) {
            "komikcast","westmanga","manhwaindo","ikiru","kiryuu_official","natsu" -> "/series/"
            "soulscans","kumopoi" -> "/comic/"
            "luvyaa","sektedoujin" -> "/"
            else -> "/manga/"
        }
        return baseUrl + path + Uri.encode(slug)
    }
    private fun SChapter.publicChapterUrl(): String = (memo["miku_public_url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    override fun getChapterUrl(chapter: SChapter): String {
        val (slug,index) = parseChapterKey(chapter.url)
        val publicUrl = chapter.publicChapterUrl()
        if (publicUrl.startsWith("https://") || publicUrl.startsWith("http://")) return publicUrl
        return if (legacyId == "komikcast") KomikcastClient.voratoonChapterUrl(slug,index) else getMangaUrl(SManga.create().apply { url=slug })
    }
    override fun imageRequest(page: Page): Request {
        val image = requireNotNull(page.imageUrl)
        val referer = MangaImageLoader.referer(image) ?: page.url.takeIf { it.startsWith("http") && it != image } ?: baseUrl + "/"
        return Request.Builder().url(image).headers(MangaSourceImageStrategy.headersFor(image,legacyId,referer)).build()
    }
    private fun MangaPost.toSourceManga() = SManga.create().apply {
        url = slug; title = this@toSourceManga.title; thumbnail_url = MangaSourceImageStrategy.resolveImageUrl(coverImage,legacyId)
        author = this@toSourceManga.author; description = synopsis; genre = this@toSourceManga.genre
        status = when {
            this@toSourceManga.status.contains("completed",true) || this@toSourceManga.status.contains("tamat",true) -> SManga.COMPLETED
            this@toSourceManga.status.contains("ongoing",true) -> SManga.ONGOING
            this@toSourceManga.status.contains("hiatus",true) || this@toSourceManga.status.equals("on-hold",true) -> SManga.ON_HIATUS
            this@toSourceManga.status.equals("end",true) || this@toSourceManga.status.equals("finished",true) -> SManga.COMPLETED
            this@toSourceManga.status.equals("drop",true) || this@toSourceManga.status.contains("cancel",true) || this@toSourceManga.status.contains("dropped",true) -> SManga.CANCELLED
            this@toSourceManga.status.equals("on-going",true) || this@toSourceManga.status.equals("berjalan",true) || this@toSourceManga.status.equals("berlanjut",true) -> SManga.ONGOING
            else -> SManga.UNKNOWN
        }
    }
    private fun chapterTimestamp(value: String?): Long {
        val raw = value.orEmpty().trim()
        if (raw.isEmpty()) return 0L
        val timestamp = runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.LocalDateTime.parse(raw.replace(' ', 'T')).atZone(java.time.ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli() }.getOrNull()
        if (timestamp != null && timestamp > 0L) return timestamp
        val normalized = miku.moe.app.MangaDateFormatter.format(raw)
        val now = System.currentTimeMillis()
        val calendar = Calendar.getInstance()
        when (normalized.lowercase(Locale.ROOT)) {
            "baru saja", "hari ini" -> return now
            "kemarin" -> { calendar.add(Calendar.DAY_OF_YEAR,-1); return calendar.timeInMillis }
        }
        val parts = normalized.split(' ')
        if (parts.size >= 3) {
            val n = parts[0].toIntOrNull()
            val field = when (parts[1].lowercase(Locale.ROOT)) {
                "detik" -> Calendar.SECOND
                "menit" -> Calendar.MINUTE
                "jam" -> Calendar.HOUR_OF_DAY
                "hari" -> Calendar.DAY_OF_YEAR
                "minggu" -> Calendar.WEEK_OF_YEAR
                "bulan" -> Calendar.MONTH
                "tahun" -> Calendar.YEAR
                else -> null
            }
            if (n != null && field != null && parts.last().equals("lalu",true)) {
                calendar.add(field,-n)
                return calendar.timeInMillis
            }
        }
        return try { SimpleDateFormat("d MMMM yyyy",Locale("id","ID")).apply { isLenient=false }.parse(normalized)?.time ?: 0L }
        catch (e: Exception) { 0L }
    }
    companion object {
        fun chapterKey(slug: String, index: Float) = "miku-chapter:" + Uri.encode(slug) + ":" + index.toString()
        fun parseChapterKey(key: String): Pair<String,Float> {
            require(key.startsWith("miku-chapter:"))
            val payload = key.removePrefix("miku-chapter:")
            return Uri.decode(payload.substringBeforeLast(':')) to payload.substringAfterLast(':').toFloat()
        }
    }
}
