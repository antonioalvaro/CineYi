package com.cineyi.monitor

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class YiMediaItem(
    val name: String,
    val folder: String,
    val url: String,
    val proxyUrl: String?,
    val sizeText: String,
    val isVideo: Boolean
)

/**
 * Lists and streams/downloads media directly from the Yi 4K+ built-in HTTP server
 * at http://192.168.42.1/DCIM/ without interrupting the port 7878 control session.
 */
class YiGalleryClient(private val host: String = "192.168.42.1") {

    fun listMedia(onResult: (List<YiMediaItem>, String?) -> Unit) {
        Thread {
            try {
                val dcimUrl = "http://$host/DCIM/"
                val rootHtml = fetchText(dcimUrl)
                val folderRegex = Regex("""href="([^"/?][^"/]*/)" """, RegexOption.IGNORE_CASE)
                val folderHrefRegex = Regex("""href="([^"/?][^"/]*/)"""", RegexOption.IGNORE_CASE)
                val folders = folderHrefRegex.findAll(rootHtml)
                    .map { it.groupValues[1].trimEnd('/') }
                    .filter { it.isNotEmpty() && it != ".." && !it.startsWith(".") }
                    .distinct()
                    .toList()

                if (folders.isEmpty()) {
                    onResult(emptyList(), "No media folders found in /DCIM/")
                    return@Thread
                }

                val items = mutableListOf<YiMediaItem>()
                val hrefRegex = Regex("""href="([^"]+)"[^>]*>([^<]*)</a>([^\r\n<]*)""", RegexOption.IGNORE_CASE)

                for (folder in folders) {
                    val folderUrl = "http://$host/DCIM/$folder/"
                    val html = try { fetchText(folderUrl) } catch (_: Exception) { continue }
                    val rawFiles = mutableListOf<Triple<String, String, String>>() // name, url, sizeText

                    for (m in hrefRegex.findAll(html)) {
                        val href = m.groupValues[1].trim()
                        if (href.startsWith("?") || href.startsWith("/") || href == "../" || href.endsWith("/")) continue
                        val name = href.substringAfterLast('/')
                        val upper = name.uppercase(Locale.US)
                        if (upper.endsWith(".MP4") || upper.endsWith(".THM") || upper.endsWith(".JPG") || upper.endsWith(".JPEG")) {
                            val tail = m.groupValues[3].trim()
                            val sizeMatch = Regex("""(\d+(?:\.\d+)?\s*[KMG]?B?)\s*$""", RegexOption.IGNORE_CASE).find(tail)
                            val sizeStr = sizeMatch?.groupValues?.get(1)?.trim() ?: ""
                            rawFiles.add(Triple(name, folderUrl + name, sizeStr))
                        }
                    }

                    // Pair _thm.mp4 AND .THM proxies with their main .MP4 clips for instant Wi-Fi playback!
                    val proxyMap = HashMap<String, String>()
                    for ((name, url, _) in rawFiles) {
                        val lower = name.lowercase(Locale.US)
                        when {
                            lower.endsWith("_thm.mp4") -> proxyMap[lower.removeSuffix("_thm.mp4")] = url
                            lower.endsWith(".thm") -> proxyMap[lower.removeSuffix(".thm")] = url
                        }
                    }

                    for ((name, url, sizeStr) in rawFiles) {
                        val lower = name.lowercase(Locale.US)
                        if (lower.endsWith("_thm.mp4") || lower.endsWith(".thm")) continue
                        val isVideo = lower.endsWith(".mp4")
                        val base = lower.removeSuffix(".mp4")
                        items.add(
                            YiMediaItem(
                                name = name,
                                folder = folder,
                                url = url,
                                proxyUrl = if (isVideo) proxyMap[base] else null,
                                sizeText = sizeStr,
                                isVideo = isVideo
                            )
                        )
                    }
                }

                // Sort newest-first by folder + filename descending
                items.sortWith(compareByDescending<YiMediaItem> { it.folder }.thenByDescending { it.name })
                onResult(items, null)
            } catch (e: Exception) {
                onResult(emptyList(), "Gallery err: ${e.message ?: "check Yi Wi-Fi"}")
            }
        }.start()
    }

    fun downloadToPhone(
        context: Context,
        item: YiMediaItem,
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {
        Thread {
            try {
                val conn = (URL(item.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 15000
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    onDone(false, "HTTP $code downloading ${item.name}")
                    return@Thread
                }
                val total = conn.contentLengthLong
                val mime = if (item.isVideo) "video/mp4" else "image/jpeg"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val collection = if (item.isVideo) {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    val relDir = if (item.isVideo) {
                        Environment.DIRECTORY_MOVIES + "/CineYi"
                    } else {
                        Environment.DIRECTORY_PICTURES + "/CineYi"
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                    }
                    val uri = context.contentResolver.insert(collection, values)
                        ?: throw IllegalStateException("MediaStore insert failed")
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        copyWithProgress(conn, total, out, onProgress)
                    }
                    conn.disconnect()
                    onDone(true, "Saved to $relDir/${item.name}")
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(
                            if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                        ),
                        "CineYi"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val outFile = File(dir, item.name)
                    FileOutputStream(outFile).use { out ->
                        copyWithProgress(conn, total, out, onProgress)
                    }
                    conn.disconnect()
                    onDone(true, "Saved to ${outFile.absolutePath}")
                }
            } catch (e: Exception) {
                onDone(false, "Download err: ${e.message}")
            }
        }.start()
    }

    private fun copyWithProgress(
        conn: HttpURLConnection,
        total: Long,
        out: java.io.OutputStream,
        onProgress: (Int) -> Unit
    ) {
        val buf = ByteArray(64 * 1024)
        var copied = 0L
        var lastPct = -1
        conn.inputStream.use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                copied += n
                if (total > 0L) {
                    val pct = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
            }
            out.flush()
        }
    }

    private fun fetchText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 6000
            requestMethod = "GET"
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
