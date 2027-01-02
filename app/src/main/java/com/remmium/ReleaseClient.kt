package com.remmium

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class AppRelease(val tag: String, val name: String, val url: String)

internal object ReleaseClient {
    private const val API = "https://api.github.com/repos/dp-sys/Remmium/releases/latest"
    private const val ASSET_PATH = "/dp-sys/Remmium/releases/download/"
    private const val APK_LIMIT = 64L * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private fun version(value: String): List<Long> =
        value.trim().removePrefix("v").removePrefix("V").split('.').map {
            it.toLongOrNull()?.takeIf { number -> number >= 0 } ?: error("Unsupported release version")
        }

    fun compare(first: String, second: String): Int {
        val a = version(first)
        val b = version(second)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (difference != 0) return difference
        }
        return 0
    }

    fun checkCall(): Call = client.newCall(Request.Builder().url(API)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "Remmium").build())

    fun latest(call: Call, installed: String): AppRelease? = call.execute().use { response ->
        if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}")
        val json = JSONObject(response.body.string())
        val tag = json.getString("tag_name")
        if (compare(tag, installed) <= 0) return null
        val assets = json.getJSONArray("assets")
        val candidates = (0 until assets.length()).map { assets.getJSONObject(it) }
            .filter { it.optString("name").endsWith(".apk", true) && !it.optString("name").contains("debug", true) }
        val asset = candidates.firstOrNull { it.optString("name").endsWith("-release.apk", true) }
            ?: candidates.firstOrNull() ?: error("The latest release has no release APK")
        val url = asset.getString("browser_download_url")
        val parsed = url.toHttpUrlOrNull()
        require(parsed != null && parsed.isHttps && parsed.host == "github.com" &&
            parsed.encodedPath.startsWith(ASSET_PATH)) { "Invalid GitHub release download URL" }
        AppRelease(tag, DownloadStorage.safeName(asset.getString("name")), url)
    }

    fun downloadCall(release: AppRelease): Call =
        client.newCall(Request.Builder().url(release.url).header("User-Agent", "Remmium").build())

    fun download(context: Context, release: AppRelease, call: Call): String {
        val temp = File.createTempFile("remmium-update-", ".apk", ProfileStorage.directory(context, context.cacheDir))
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download returned HTTP ${response.code}")
                require(response.request.url.isHttps) { "Insecure update download" }
                val size = response.body.contentLength()
                require(size <= APK_LIMIT) { "APK is too large" }
                response.body.byteStream().use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            if (call.isCanceled()) throw IOException("Update cancelled")
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= APK_LIMIT) { "APK is too large" }
                            output.write(buffer, 0, count)
                        }
                        if (size >= 0 && total != size) throw IOException("Incomplete APK download")
                    }
                }
            }
            verifyApk(context, release, temp)
            return DownloadStorage.publish(context, temp, release.name) {
                if (call.isCanceled()) throw IOException("Update cancelled")
            }
        } finally {
            temp.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(context: Context, release: AppRelease, file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: error("Downloaded file is not a valid APK")
        require(archive.packageName == context.packageName) { "APK belongs to a different app" }
        require(compare(archive.versionName.orEmpty(), release.tag) == 0) { "APK version differs from the release tag" }
        fun code(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        fun signatures(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners?.toSet() else info.signatures?.toSet()
        val signed = signatures(installed)
        require(!signed.isNullOrEmpty() && signed == signatures(archive)) { "APK signing key differs from the installed app" }
        require(code(archive) > code(installed)) { "APK is not an upgrade" }
    }
}
