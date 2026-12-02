package org.koitharu.kotatsu.backup

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.core.db.entity.ChapterEntity
import org.koitharu.kotatsu.core.db.entity.MangaEntity
import org.koitharu.kotatsu.core.db.entity.TagEntity
import org.koitharu.kotatsu.favourites.data.FavouriteCategoryEntity
import org.koitharu.kotatsu.favourites.data.FavouriteEntity
import org.koitharu.kotatsu.history.data.HistoryEntity
import org.koitharu.kotatsu.mihon.MihonExtensionManager
import org.koitharu.kotatsu.mihon.builtin.BuiltinMangaSource
import org.koitharu.kotatsu.mihon.builtin.BuiltinSourceRegistry
import org.koitharu.kotatsu.mihon.model.mihonChapterId
import org.koitharu.kotatsu.mihon.model.mihonMangaId
import org.koitharu.kotatsu.parsers.util.longHashCode
import org.koitharu.kotatsu.tracker.data.TrackEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import eu.kanade.tachiyomi.source.model.SManga

@Singleton
class LegacyMikuBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: MangaDatabase,
    private val registry: BuiltinSourceRegistry,
    private val manager: MihonExtensionManager,
) {
    private val mutex = Mutex()
    private val archive = AtomicFile(File(context.filesDir, "miku_legacy_history.json"))

    private data class Identity(val source: BuiltinMangaSource, val slug: String) {
        val sourceName get() = "MIHON_" + source.id
        val id get() = mihonMangaId(sourceName,slug)
        val mangaKey get() = source.legacyId + ":" + slug
        fun chapter(number: Float, title: String, index: Int = 0): ChapterEntity {
            val url = BuiltinMangaSource.chapterKey(slug,number)
            return ChapterEntity(mihonChapterId(sourceName,url),id,title,number,0,url,null,0L,null,sourceName,index)
        }
    }

    private fun identity(row: JSONObject): Identity {
        val source = requireNotNull(registry.find(row.getString("sourceId"))) { "Unknown source: " + row.optString("sourceId") }
        val slug = row.getString("slug").trim()
        require(slug.isNotEmpty() && slug.length <= 4096)
        return Identity(source,slug)
    }

    private suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        val input = requireNotNull(context.contentResolver.openInputStream(uri))
        input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                require(output.size() + n <= MAX_BYTES) { "Backup too large" }
                output.write(buffer,0,n)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    private fun write(uri: Uri, value: String) {
        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { it.write(value.toByteArray(Charsets.UTF_8)) }
    }

    private fun cipher(mode: Int): Cipher {
        val key = MessageDigest.getInstance("SHA-256").digest("Miku01v-Manga-Favorite-Backup-Key".toByteArray(Charsets.UTF_8)).copyOf(16)
        return Cipher.getInstance("AES/ECB/PKCS5Padding").apply { init(mode,SecretKeySpec(key,"AES")) }
    }

    private fun arrayRows(array: JSONArray): List<JSONObject> {
        require(array.length() <= 20000) { "Too many backup entries" }
        return List(array.length()) { array.getJSONObject(it) }
    }

    private fun chapterNumber(row: JSONObject): Float = row.getDouble("chapterIndex").toFloat().also {
        require(it.isFinite() && it >= 0f)
    }

    private fun status(value: String): String? = when {
        value.contains("ongoing",true) -> "ONGOING"
        value.contains("completed",true) || value.contains("tamat",true) -> "FINISHED"
        value.contains("hiatus",true) -> "PAUSED"
        value.contains("cancel",true) -> "ABANDONED"
        else -> null
    }

    private suspend fun upsertManga(key: Identity,row: JSONObject) {
        val old = db.getMangaDao().find(key.id)
        if (old != null) {
            require(old.manga.source == key.sourceName && old.manga.url == key.slug) { "Manga identity collision" }
            return
        }
        val tags = row.optString("genre").split(',').mapNotNull { value ->
            val title = value.trim()
            if (title.isEmpty()) null else TagEntity(("${title.lowercase(Locale.ROOT)}:${key.sourceName}").longHashCode(),title,title.lowercase(Locale.ROOT),key.sourceName,false)
        }.distinctBy { it.id }
        if (tags.isNotEmpty()) db.getTagsDao().upsert(tags)
        val title = row.optString("title").ifBlank { key.slug }
        val manga = MangaEntity(
            id=key.id,title=title,altTitles=null,url=key.slug,
            publicUrl=key.source.getMangaUrl(SManga.create().apply { url=key.slug; this.title=title }),
            rating=-1f,isNsfw=false,contentRating=null,
            coverUrl=row.optString("cover"),largeCoverUrl=null,state=status(row.optString("status")),
            authors=row.optString("author").takeIf { it.isNotBlank() },
            description=row.optString("synopsis").takeIf { it.isNotBlank() },
            source=key.sourceName,sourceTitle=key.source.name,
        )
        db.getMangaDao().upsert(manga,tags)
    }

    private suspend fun favouriteCategory(): Long {
        val dao = db.getFavouriteCategoriesDao()
        dao.findAll().firstOrNull { it.title == "Miku Moe" && it.deletedAt == 0L }?.let {
            if (!it.track) dao.updateTracking(it.categoryId.toLong(),true)
            return it.categoryId.toLong()
        }
        return dao.insert(FavouriteCategoryEntity(0,System.currentTimeMillis(),dao.getNextSortKey(),"Miku Moe","NEWEST",true,false,true,0L))
    }

    private fun latestNumber(value: String): Float? =
        Regex("(?i)(?:chapter|ch[.]?)?\\s*([0-9]+(?:[.,][0-9]+)?)").find(value)?.groupValues?.get(1)?.replace(',','.')?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f }

    suspend fun importFavorites(uri: Uri): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            manager.ensureReady()
            val content = read(uri).trim()
            val value = Regex("^const\\s+MIKU_MANGA_FAVORITES_AES\\s*=\\s*\"([A-Za-z0-9+/=\\s]+)\"\\s*;?$").matchEntire(content)?.groupValues?.get(1)
                ?: content.also { require(it.matches(Regex("[A-Za-z0-9+/=\\s]+"))) { "Invalid Miku Moe favorite backup" } }
            val plain = cipher(Cipher.DECRYPT_MODE).doFinal(Base64.decode(value,Base64.DEFAULT)).toString(Charsets.UTF_8)
            val items = arrayRows(JSONArray(plain)).map { identity(it) to it }.distinctBy { it.first.id }
            db.withTransaction {
                val category = favouriteCategory()
                val now = System.currentTimeMillis()
                items.forEachIndexed { i,(key,row) ->
                    upsertManga(key,row)
                    if (db.getFavouritesDao().findCategoriesIds(key.id).isEmpty()) {
                        db.getFavouritesDao().upsert(FavouriteEntity(key.id,category,i,false,now,0L))
                    } else if (db.getFavouritesDao().findCategoriesIds(key.id).none { it == category }) {
                        db.getFavouritesDao().upsert(FavouriteEntity(key.id,category,i,false,now,0L))
                    }
                    if (db.getTracksDao().find(key.id) == null) {
                        val number = latestNumber(row.optString("latestChapter"))
                        val latest = number?.let { key.chapter(it,"Chapter " + it) }
                        if (latest != null) {
                            db.getTracksDao().upsert(TrackEntity(key.id,latest.chapterId,0,0L,0L,TrackEntity.RESULT_NONE,null))
                        }
                    }
                }
            }
            items.size
        }
    }

    private fun rowOf(manga: MangaEntity,tags: List<TagEntity>,source: BuiltinMangaSource): JSONObject =
        JSONObject().put("slug",manga.url).put("sourceId",source.legacyId).put("sourceLabel",source.name)
            .put("title",manga.title).put("cover",manga.coverUrl).put("author",manga.authors.orEmpty())
            .put("status",when (manga.state) { "ONGOING" -> "Ongoing"; "FINISHED" -> "Completed"; "PAUSED" -> "Hiatus"; else -> "" })
            .put("synopsis",manga.description.orEmpty()).put("genre",tags.joinToString(", ") { it.title })
            .put("info","").put("typeLabel","").put("latestChapter","").put("latestChapterDate","").put("totalChapters",0)

    private fun sourceOf(manga: MangaEntity): BuiltinMangaSource? =
        manga.source.removePrefix("MIHON_").toLongOrNull()?.let(registry::find)

    private suspend fun chapterMetadata(row: JSONObject,manga: MangaEntity): List<ChapterEntity> {
        val chapters = db.getChaptersDao().findAll(manga.id)
        val newest = chapters.maxByOrNull { it.number }
        row.put("totalChapters",chapters.size)
        row.put("latestChapter",newest?.let { "Chapter " + it.number.toString().removeSuffix(".0") }.orEmpty())
        return chapters
    }

    suspend fun exportFavorites(uri: Uri): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            manager.ensureReady()
            val rows = JSONArray()
            val all = db.getFavouritesDao().dump().toList().filter { it.favourite.deletedAt == 0L }.distinctBy { it.manga.id }
            for (entry in all) {
                val source = sourceOf(entry.manga) ?: error("Cannot export unsupported source: " + entry.manga.source)
                val row = rowOf(entry.manga,entry.tags,source)
                chapterMetadata(row,entry.manga)
                rows.put(row)
            }
            val encoded = Base64.encodeToString(cipher(Cipher.ENCRYPT_MODE).doFinal(rows.toString().toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
            write(uri,"const MIKU_MANGA_FAVORITES_AES = \"" + encoded + "\";")
            rows.length()
        }
    }

    private fun emptyHistory() = JSONObject().put("format","miku_moe_history_backup").put("version",1).put("kind","manga")
        .put("exportedAt",System.currentTimeMillis()).put("history",JSONArray()).put("chapterProgress",JSONArray())

    private fun readArchive(): JSONObject =
        if (archive.baseFile.exists()) archive.openRead().use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) } else emptyHistory()

    private fun saveArchive(root: JSONObject) {
        val stream = archive.startWrite()
        try { stream.write(root.toString().toByteArray(Charsets.UTF_8)); archive.finishWrite(stream) }
        catch (e: Exception) { archive.failWrite(stream); throw e }
    }

    private fun mergeRows(old: JSONArray,new: JSONArray,time: String): JSONArray {
        val rows = LinkedHashMap<String,JSONObject>()
        for (array in listOf(old,new)) for (row in arrayRows(array)) {
            val key = row.getString("key")
            require(key.isNotBlank())
            if (rows[key] == null || row.optLong(time) >= rows.getValue(key).optLong(time)) rows[key] = row
        }
        return JSONArray(rows.values.toList())
    }

    private fun validateHistory(root: JSONObject) {
        require(root.getString("format") == "miku_moe_history_backup" && root.getInt("version") == 1 && root.getString("kind") == "manga")
        for (row in arrayRows(root.getJSONArray("history"))) {
            val key=identity(row)
            chapterNumber(row)
            require(row.getString("key").startsWith(key.mangaKey + ":") && row.getString("dayKey").isNotBlank())
            require(row.getLong("time") >= 0L)
        }
        for (row in arrayRows(root.getJSONArray("chapterProgress"))) {
            val key=identity(row)
            val n=chapterNumber(row)
            require(row.getString("mangaKey") == key.mangaKey && row.getString("key") == key.mangaKey + "_" + n)
            require(row.getLong("updatedAt") >= 0L)
        }
    }

    private fun dayKey(time: Long): String = Calendar.getInstance().apply { timeInMillis=time }.let { it.get(Calendar.YEAR).toString() + "-" + it.get(Calendar.DAY_OF_YEAR) }

    suspend fun importHistory(uri: Uri): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            manager.ensureReady()
            val incoming = JSONObject(read(uri))
            validateHistory(incoming)
            val old = readArchive()
            val merged = emptyHistory().put("history",mergeRows(old.getJSONArray("history"),incoming.getJSONArray("history"),"time"))
                .put("chapterProgress",mergeRows(old.getJSONArray("chapterProgress"),incoming.getJSONArray("chapterProgress"),"updatedAt"))
            val history = arrayRows(incoming.getJSONArray("history"))
            val progress = arrayRows(incoming.getJSONArray("chapterProgress")).groupBy { identity(it).id }
            db.withTransaction {
                for ((key,rows) in history.groupBy { identity(it).id }.values.map { identity(it.first()) to it }) {
                    val latest=rows.maxByOrNull { it.optLong("time") } ?: continue
                    upsertManga(key,latest)
                    val existingChapters=db.getChaptersDao().findAll(key.id)
                    val byNumber=existingChapters.associateBy { it.number }.toMutableMap()
                    for (row in rows + progress[key.id].orEmpty()) {
                        val n=chapterNumber(row)
                        if (n !in byNumber) byNumber[n]=key.chapter(n,row.optString("chapterTitle").ifBlank { "Chapter " + n.toString().removeSuffix(".0") })
                    }
                    val chapters=byNumber.values.sortedBy { it.number }.mapIndexed { index,chapter -> chapter.copy(index=index) }
                    db.getChaptersDao().replaceAll(key.id,chapters)
                    val current=db.getHistoryDao().findIncludingDeleted(key.id)
                    val whenRead=latest.getLong("time")
                    if (current == null || maxOf(current.updatedAt,current.deletedAt) < whenRead) {
                        val n=chapterNumber(latest)
                        val chapter=byNumber.getValue(n)
                        val checkpoint=progress[key.id].orEmpty().filter { chapterNumber(it)==n }.maxByOrNull { it.optLong("updatedAt") }
                        val pageRow=if (checkpoint != null && checkpoint.optLong("updatedAt") >= whenRead) checkpoint else latest
                        val total=pageRow.optInt("totalPages",1).coerceAtLeast(1)
                        val page=pageRow.optInt("page").coerceIn(0,total-1)
                        val count=maxOf(latest.optInt("totalChapters"),chapters.size,1)
                        val position=chapters.indexOfFirst { it.chapterId==chapter.chapterId }.coerceAtLeast(0)
                        db.getHistoryDao().upsert(HistoryEntity(key.id,current?.createdAt ?: whenRead,maxOf(whenRead,pageRow.optLong("updatedAt")),chapter.chapterId,page,0f,((position + (page+1f)/total)/count).coerceIn(0f,1f),0L,count))
                    }
                }
                for ((id,rows) in progress) {
                    if (history.any { identity(it).id == id }) continue
                    val key=identity(rows.first())
                    val entry=db.getMangaDao().find(id) ?: continue
                    val byNumber=db.getChaptersDao().findAll(id).associateBy { it.number }.toMutableMap()
                    rows.forEach { row -> val n=chapterNumber(row); if (n !in byNumber) byNumber[n]=key.chapter(n,"Chapter " + n.toString().removeSuffix(".0")) }
                    db.getChaptersDao().replaceAll(entry.manga.id,byNumber.values.sortedBy { it.number }.mapIndexed { i,c -> c.copy(index=i) })
                }
            }
            saveArchive(merged)
            history.size
        }
    }

    suspend fun exportHistory(uri: Uri): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            manager.ensureReady()
            val archived=readArchive()
            val rows=JSONArray()
            val progress=JSONArray()
            val activeKeys=HashSet<String>()
            for (entry in db.getHistoryDao().dump().toList().filter { it.history.deletedAt == 0L }) {
                val source=sourceOf(entry.manga) ?: error("Cannot export unsupported source: " + entry.manga.source)
                val row=rowOf(entry.manga,entry.tags,source)
                val chapters=chapterMetadata(row,entry.manga)
                val h=entry.history
                val chapter=chapters.firstOrNull { it.chapterId==h.chapterId } ?: error("History chapter unavailable: " + entry.manga.title)
                val key=Identity(source,entry.manga.url)
                activeKeys.add(key.mangaKey)
                val day=dayKey(h.updatedAt)
                val archivedProgress=arrayRows(archived.getJSONArray("chapterProgress")).firstOrNull { it.optString("key")==key.mangaKey + "_" + chapter.number }
                val total=maxOf(h.page+1,archivedProgress?.optInt("totalPages",1) ?: 1)
                row.put("key",key.mangaKey + ":" + day).put("dayKey",day)
                    .put("chapterIndex",chapter.number.toDouble()).put("chapterTitle",chapter.title)
                    .put("chapterSlug","").put("chapterId","").put("page",h.page)
                    .put("totalPages",total).put("time",h.updatedAt).put("position",chapter.index)
                rows.put(row)
                progress.put(JSONObject().put("key",key.mangaKey + "_" + chapter.number).put("mangaKey",key.mangaKey)
                    .put("sourceId",source.legacyId).put("slug",entry.manga.url).put("chapterIndex",chapter.number.toDouble())
                    .put("page",h.page).put("totalPages",total).put("updatedAt",h.updatedAt))
            }
            val archivedRows=JSONArray(arrayRows(archived.getJSONArray("history")).filter { db.getHistoryDao().findIncludingDeleted(identity(it).id)?.deletedAt?.let { deleted -> deleted == 0L } ?: true })
            val archivedProgress=JSONArray(arrayRows(archived.getJSONArray("chapterProgress")).filter { db.getHistoryDao().findIncludingDeleted(identity(it).id)?.deletedAt?.let { deleted -> deleted == 0L } ?: true })
            val result=emptyHistory().put("history",mergeRows(archivedRows,rows,"time"))
                .put("chapterProgress",mergeRows(archivedProgress,progress,"updatedAt"))
            write(uri,result.toString())
            result.getJSONArray("history").length()
        }
    }

    companion object {
        private const val MAX_BYTES=32*1024*1024
    }
}
