package com.cineyi.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class CachedModChannel(
    val version: String,
    val summary: String,
    val file: File
) {
    val exists: Boolean get() = file.exists() && file.length() > 100
}

/**
 * Downloads and caches Stable & Beta autoexec.ash scripts from GitHub
 * (antonioalvaro/CineYi) so the app can install/update the Yi 4K+ over 5 GHz Wi-Fi
 * with zero PC or SD-card removal.
 */
class AshUpdater(private val context: Context) {

    private val cacheDir = File(context.filesDir, "ash_cache").apply { mkdirs() }
    private val manifestFile = File(cacheDir, "manifest.json")
    private val stableFile = File(cacheDir, "cineyi_stable.ash")
    private val betaFile = File(cacheDir, "cineyi_beta.ash")

    private val baseRawUrl = "https://raw.githubusercontent.com/antonioalvaro/CineYi/main/scripts/"

    fun getStable(): CachedModChannel {
        val (ver, sum) = readManifestChannel("stable", "Stable (not fetched yet)", "")
        return CachedModChannel(ver, sum, stableFile)
    }

    fun getBeta(): CachedModChannel {
        val (ver, sum) = readManifestChannel("beta", "Beta (not fetched yet)", "")
        return CachedModChannel(ver, sum, betaFile)
    }

    private fun readManifestChannel(key: String, defVer: String, defSum: String): Pair<String, String> {
        if (!manifestFile.exists()) return defVer to defSum
        return try {
            val root = JSONObject(manifestFile.readText())
            val obj = root.optJSONObject(key) ?: return defVer to defSum
            obj.optString("version", defVer) to obj.optString("summary", defSum)
        } catch (_: Exception) {
            defVer to defSum
        }
    }

    /**
     * Finds an internet-capable network (mobile data or home Wi-Fi) so downloading
     * from GitHub works even while the process is bound to the Yi 4K+ Wi-Fi AP!
     */
    private fun findInternetNetwork(): Network? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadText(urlStr: String, net: Network?): String {
        val url = URL(urlStr)
        val conn = (if (net != null) net.openConnection(url) else url.openConnection()) as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.setRequestProperty("Cache-Control", "no-cache")
        try {
            if (conn.responseCode != 200) {
                throw RuntimeException("HTTP ${conn.responseCode} for $urlStr")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally {
            conn.disconnect()
        }
    }

    fun fetchFromGitHub(onDone: (Boolean, String) -> Unit) {
        Thread({
            try {
                val net = findInternetNetwork()
                val manifestText = downloadText("${baseRawUrl}manifest.json", net)
                val manifest = JSONObject(manifestText)
                val stableName = manifest.getJSONObject("stable").getString("file")
                val betaName = manifest.getJSONObject("beta").getString("file")

                val stableText = downloadText("${baseRawUrl}$stableName", net)
                val betaText = downloadText("${baseRawUrl}$betaName", net)

                if (!stableText.contains("writel") || !betaText.contains("writel")) {
                    throw RuntimeException("Downloaded .ash failed sanity check")
                }

                manifestFile.writeText(manifestText)
                stableFile.writeText(stableText)
                betaFile.writeText(betaText)

                val sVer = manifest.getJSONObject("stable").optString("version", "Stable")
                val bVer = manifest.getJSONObject("beta").optString("version", "Beta")
                onDone(true, "Downloaded $sVer & $bVer from GitHub!")
            } catch (e: Exception) {
                onDone(false, "Fetch failed: ${e.message ?: "connect to internet/mobile data"}")
            }
        }, "CineYi-AshFetch").start()
    }
}
