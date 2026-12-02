package org.koitharu.kotatsu.core.github

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.network.BaseHttpClient
import org.koitharu.kotatsu.core.util.ext.asArrayList
import org.koitharu.kotatsu.core.util.ext.printStackTraceDebug
import org.koitharu.kotatsu.parsers.util.await
import org.koitharu.kotatsu.parsers.util.json.mapJSONNotNull
import org.koitharu.kotatsu.parsers.util.parseJsonArray
import org.koitharu.kotatsu.parsers.util.runCatchingCancellable
import org.koitharu.kotatsu.parsers.util.suspendlazy.getOrNull
import javax.inject.Inject
import javax.inject.Singleton

private const val CONTENT_TYPE_APK = "application/vnd.android.package-archive"

@Singleton
class AppUpdateRepository @Inject constructor(
	@BaseHttpClient private val okHttp: OkHttpClient,
	@ApplicationContext context: Context,
) {

	private val availableUpdate = MutableStateFlow<AppVersion?>(null)
	private val releasesUrl = "https://mikumoe.my.id/app-update/index.json"
	private val currentVersionCode = org.koitharu.kotatsu.BuildConfig.VERSION_CODE.toLong()
	private val currentVersionName = context.packageManager
		.getPackageInfo(context.packageName, 0)
		.versionName
		.orEmpty()

	val isUpdateAvailable: Boolean
		get() = availableUpdate.value != null

	fun observeAvailableUpdate() = availableUpdate.asStateFlow()

	suspend fun getAvailableVersions(): List<AppVersion> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(releasesUrl).header("Accept", "application/json").header("Cache-Control", "no-cache").build()
        val root = okHttp.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            check(response.request.url.isHttps && response.request.url.host == "mikumoe.my.id")
            val body = response.body ?: error("Empty update catalog")
            val source = body.source()
            check(!source.request(98305L))
            JSONObject(source.readUtf8())
        }
        check(root.getInt("schemaVersion") == 1)
        if (!root.optBoolean("enabled", true)) return@withContext emptyList()
        val app = root.getJSONObject("app")
        val update = root.getJSONObject("update")
        val code = app.getLong("versionCode")
        val name = app.getString("versionName")
        val buttons = update.optJSONArray("buttons")
        val url = buttons?.find { it.optString("type") == "url" && it.optString("url").startsWith("https://") }?.getString("url")
            ?: "https://update.mikumoe.my.id"
        val notes = update.optJSONArray("changelog")
        val description = buildString {
            appendLine(update.optString("subtitle"))
            if (notes != null) for (i in 0 until notes.length()) appendLine("- " + notes.getString(i))
        }
        listOf(AppVersion(id = code, name = name, url = url, apkSize = 0L, apkUrl = url, description = description))
    }

	suspend fun fetchUpdate(): AppVersion? = withContext(Dispatchers.Default) {
		if (!isUpdateSupported()) {
			return@withContext null
		}
		runCatchingCancellable {
			getAvailableVersions().filter { it.id > currentVersionCode }.maxByOrNull { it.id }
		}.onFailure {
			it.printStackTraceDebug()
		}.onSuccess {
			availableUpdate.value = it
		}.getOrNull()
	}

	@Suppress("KotlinConstantConditions")
	suspend fun isUpdateSupported(): Boolean {
		return true
	}

	private inline fun JSONArray.find(predicate: (JSONObject) -> Boolean): JSONObject? {
		val size = length()
		for (i in 0 until size) {
			val jo = getJSONObject(i)
			if (predicate(jo)) {
				return jo
			}
		}
		return null
	}
}
