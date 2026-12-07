package com.expressive.music.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request
import java.io.File

data class UpdateInfo(
    val version: String,
    val downloadUrl: String,
    val notes: String,
)

/**
 * Автообновление приложения через GitHub Releases API (dr-lexus-dr/Music-Expressive).
 */
object AppUpdater {

    private const val RELEASES_URL =
        "https://api.github.com/repos/dr-lexus-dr/Music-Expressive/releases/latest"

    fun isNewerVersion(remote: String, current: String): Boolean {
        val r = parseParts(remote)
        val c = parseParts(current)
        val maxLen = maxOf(r.size, c.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun parseParts(version: String): List<Int> = version
        .trim()
        .removePrefix("v")
        .removePrefix("V")
        .substringBefore('-')
        .split('.')
        .mapNotNull { it.toIntOrNull() }

    suspend fun checkLatest(currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = runCatching {
            Http.bodyString(
                RELEASES_URL,
                headers = mapOf("Accept" to "application/vnd.github+json"),
            )
        }.getOrNull() ?: return@withContext null

        val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return@withContext null
        val tag = (root["tag_name"] as? JsonPrimitive)?.contentOrNull ?: return@withContext null
        if (!isNewerVersion(tag, currentVersion)) return@withContext null

        val assets = root["assets"] as? JsonArray ?: return@withContext null
        val apkUrl = assets.filterIsInstance<JsonObject>()
            .firstOrNull { obj ->
                (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().endsWith(".apk", ignoreCase = true)
            }
            ?.let { (it["browser_download_url"] as? JsonPrimitive)?.contentOrNull }
            ?: return@withContext null

        val notes = (root["body"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        UpdateInfo(version = tag, downloadUrl = apkUrl, notes = notes)
    }

    suspend fun downloadAndInstall(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(dir, "ExpressiveMusic-update.apk")

        val downloaded = runCatching {
            val request = Request.Builder().url(apkUrl).build()
            Http.newCall(request).use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                val total = body.contentLength()
                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        var readTotal = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            if (total > 0) {
                                onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                true
            }
        }.getOrDefault(false)

        if (!downloaded || !apkFile.exists()) return@withContext false

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        true
    }
}
