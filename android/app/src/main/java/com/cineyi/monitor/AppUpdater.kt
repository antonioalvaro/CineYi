package com.cineyi.monitor

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val currentVersionCode: Long,
    val currentVersionName: String
) {
    val isUpdateAvailable: Boolean get() = versionCode > currentVersionCode
}

/**
 * Checks GitHub Releases ("latest") for a newer CineYi APK, downloads it,
 * and launches Android's native 1-tap in-place package installer via FileProvider.
 */
class AppUpdater(private val context: Context) {

    private val versionUrl = "https://github.com/antonioalvaro/CineYi/releases/download/latest/version.json"

    fun currentVersion(): Pair<Long, String> {
        return try {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            Pair(code, pi.versionName ?: "0.3.0")
        } catch (_: Exception) {
            Pair(0L, "0.3.0")
        }
    }

    private fun openInternetConnection(urlStr: String): HttpURLConnection {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val internetNet = cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val url = URL(urlStr)
        val conn = if (internetNet != null) {
            internetNet.openConnection(url) as HttpURLConnection
        } else {
            url.openConnection() as HttpURLConnection
        }
        conn.connectTimeout = 6000
        conn.readTimeout = 20000
        conn.instanceFollowRedirects = true
        return conn
    }

    fun checkForUpdate(onResult: (AppUpdateInfo?, String?) -> Unit) {
        Thread {
            try {
                val conn = openInternetConnection(versionUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    onResult(null, "Update check failed (HTTP $code — connect to internet first)")
                    return@Thread
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val j = JSONObject(text)
                val remoteCode = j.optLong("versionCode", 0L)
                val remoteName = j.optString("versionName", "latest")
                val apkUrl = j.optString("apkUrl", "https://github.com/antonioalvaro/CineYi/releases/download/latest/CineYi-latest.apk")
                val (curCode, curName) = currentVersion()
                onResult(AppUpdateInfo(remoteCode, remoteName, apkUrl, curCode, curName), null)
            } catch (e: Exception) {
                onResult(null, "Update check err: ${e.message ?: "no internet"}")
            }
        }.start()
    }

    fun downloadAndInstall(
        apkUrl: String,
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {
        Thread {
            try {
                val conn = openInternetConnection(apkUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    onDone(false, "APK download failed (HTTP $code)")
                    return@Thread
                }
                val total = conn.contentLengthLong
                val dir = context.getExternalFilesDir(null) ?: context.cacheDir
                val outFile = File(dir, "CineYi-update.apk")
                val buf = ByteArray(64 * 1024)
                var copied = 0L
                var lastPct = -1
                FileOutputStream(outFile).use { out ->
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
                conn.disconnect()

                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
                onDone(true, "Opening Android installer...")
            } catch (e: Exception) {
                onDone(false, "Install err: ${e.message}")
            }
        }.start()
    }
}
