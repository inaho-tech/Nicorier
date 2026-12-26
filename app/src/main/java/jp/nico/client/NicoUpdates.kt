package jp.nico.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal object NicoUpdates {
    const val releases = "https://github.com/inaho-tech/Nicorier/releases"
    private const val latestRelease = "https://api.github.com/repos/inaho-tech/Nicorier/releases/latest"
    private val client = OkHttpClient()
    private val versionPattern = Regex("""[vV]?(\d+)\.(\d+)\.(\d+)""")
    private val digestPattern = Regex("sha256:([0-9a-fA-F]{64})")

    data class Release(val version: String, val apk: String?, val size: Long?, val digest: String?)

    @Suppress("DEPRECATION")
    private fun installed(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0)

    suspend fun check(context: Context): Release? = withContext(Dispatchers.IO) {
        val local = version(installed(context).versionName.orEmpty()) ?: throw IOException("Invalid local version")
        val request = Request.Builder().url(latestRelease).header("Accept", "application/vnd.github+json").build()
        val release = client.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IOException("Release check failed (${response.code})")
            JSONObject(response.body.string())
        }
        val latest = release.getString("tag_name")
        val remote = version(latest) ?: throw IOException("Invalid release tag")
        val difference = remote.zip(local).firstOrNull { (a, b) -> a != b }
        if (difference == null || difference.first < difference.second) return@withContext null
        val assets = release.optJSONArray("assets")
        val apk = if (assets == null) null else (0 until assets.length()).mapNotNull(assets::optJSONObject)
            .filter { it.optString("state") == "uploaded" && it.optString("name").endsWith(".apk", true) }
            .filter { it.optString("browser_download_url").startsWith("$releases/download/") }
            .maxByOrNull {
                val name = it.optString("name").lowercase()
                (if ("release" in name) 4 else 0) + (if ("debug" !in name) 2 else 0) +
                    (if ("universal" in name) 1 else 0)
            }
        Release(latest, apk?.optString("browser_download_url"), apk?.optLong("size")?.takeIf { it > 0 },
            apk?.optString("digest")?.let { digestPattern.matchEntire(it)?.groupValues?.get(1) })
    }

    private fun version(value: String): List<Int>? {
        val parts = versionPattern.matchEntire(value)?.groupValues?.drop(1) ?: return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    @Suppress("DEPRECATION")
    suspend fun download(context: Context, release: Release, progress: suspend (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val url = release.apk?.toHttpUrlOrNull() ?: throw IOException("Missing release APK")
            val directory = File(context.cacheDir, "updates").apply { mkdirs() }
            val output = File(directory, "Nicorier-${release.version}.apk")
            val partial = File.createTempFile("nicorier-", ".apk", directory)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful || !response.request.url.isHttps) throw IOException("APK download failed")
                    val total = release.size ?: response.body.contentLength().takeIf { it > 0 }
                    var copied = 0L
                    var lastReported = 0L
                    response.body.byteStream().use { input ->
                        partial.outputStream().buffered().use { file ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                file.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                copied += count
                                if (copied - lastReported >= 256 * 1024) {
                                    progress(total?.let { (copied.toDouble() / it).toFloat().coerceIn(0f, 1f) })
                                    lastReported = copied
                                }
                            }
                        }
                    }
                    if (total != null && total != copied) throw IOException("Incomplete APK")
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.digest != null && !actual.equals(release.digest, true)) throw IOException("Invalid APK digest")
                val apk = context.packageManager.getPackageArchiveInfo(partial.path, 0)
                if (apk == null || apk.packageName != context.packageName ||
                    PackageInfoCompat.getLongVersionCode(apk) <= PackageInfoCompat.getLongVersionCode(installed(context))) {
                    throw IOException("Incompatible update APK")
                }
                output.delete()
                if (!partial.renameTo(output)) throw IOException("Could not save APK")
                output
            } finally {
                partial.delete()
            }
        }

    fun permissionIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    fun installIntent(context: Context, apk: File): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.updates", apk),
            "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
