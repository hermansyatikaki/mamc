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
class BuiltinSourceRegistry @Inject constructor(private val bridge: KotoInjektBridge) {
    private val sources by lazy {
        bridge.initialize()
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
    private val sorts = when (legacyId) {
        "manhwalist" -> arrayOf("latest","popular","update","added","default","az","za","project")
        "klikmanga" -> arrayOf("latest","popular","trending","catalog_latest")
        "komiku_org" -> arrayOf("latest","popular","trending","ranking","project")
        "komikcast" -> arrayOf("latest","popular","completed")
        else -> arrayOf("latest","popular")
    }
    private class SortFilter(val keys: Array<String>) : Filter.Select<String>("Sort", keys)
    private class GenreFilter : Filter.Text("Genre")
    override fun getFilterList() = FilterList(SortFilter(sorts), GenreFilter())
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
    private suspend fun list(page: Int, sort: String, query: String, genre: String): MangasPage {
        val (items,next) = request<ArrayList<MangaPost>> { parser.list(page,sort,query,genre,it) }
        return MangasPage(items.filter { it.slug.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.slug }.map { it.toSourceManga() },next)
    }
    override suspend fun getPopularManga(page: Int) = list(page,"popular","","")
    override suspend fun getLatestUpdates(page: Int) = list(page,"latest","","")
    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.filterIsInstance<SortFilter>().firstOrNull()?.let { it.keys.getOrNull(it.state) } ?: "latest"
        val genre = filters.filterIsInstance<GenreFilter>().firstOrNull()?.state.orEmpty()
        return list(page,sort,query,genre)
    }
    override suspend fun getMangaDetails(manga: SManga): SManga =
        request<MangaPost> { parser.detail(manga.url,it) }.first.toSourceManga().apply { url = manga.url; initialized = true }
    override suspend fun getChapterList(manga: SManga): List<SChapter> =
        request<ArrayList<MangaChapter>> { parser.chapters(manga.url,it) }.first
            .distinctBy { it.index }.sortedByDescending { it.index }.map { chapter ->
                SChapter.create().apply {
                    url = chapterKey(manga.url,chapter.index)
                    name = chapter.title
                    chapter_number = chapter.index
                    date_upload = runCatching { SimpleDateFormat("d MMMM yyyy", Locale("id","ID")).parse(chapter.date)?.time ?: 0L }.getOrDefault(0L)
                }
            }
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug,index) = parseChapterKey(chapter.url)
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
            "soulscans" -> "/comic/"
            "luvyaa","sektedoujin" -> "/"
            else -> "/manga/"
        }
        return baseUrl + path + Uri.encode(slug)
    }
    override fun getChapterUrl(chapter: SChapter): String {
        val (slug,index) = parseChapterKey(chapter.url)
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
            this@toSourceManga.status.contains("hiatus",true) -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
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
