package com.cineyi.monitor

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    private val cacheDir = File(context.filesDir, "ash_cache").apply {
        mkdirs()
        seedFromBundledAssets(this)
    }
    private val manifestFile = File(cacheDir, "manifest.json")
    private val stableFile = File(cacheDir, "cineyi_stable.ash")
    private val betaFile = File(cacheDir, "cineyi_beta.ash")

    private val baseRawUrl = "https://raw.githubusercontent.com/antonioalvaro/CineYi/main/scripts/"

    /** Copies bundled Stable & Beta .ash files from APK assets if not already cached (works 100% offline!). */
    private fun seedFromBundledAssets(dir: File) {
        for (name in listOf("manifest.json", "cineyi_stable.ash", "cineyi_beta.ash")) {
            val dst = File(dir, name)
            if (!dst.exists() || dst.length() < 20) {
                try {
                    context.assets.open(name).use { inp ->
                        dst.writeBytes(inp.readBytes())
                    }
                } catch (_: Exception) {}
            }
        }
    }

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

    private fun findValidatedInternetNetwork(cm: ConnectivityManager): Network? {
        return try {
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

    /**
     * If currently on the offline Yi 4K+ AP, temporarily requests a cellular internet
     * network so GitHub downloads work without disconnecting from the camera!
     */
    private fun acquireCellularNetwork(cm: ConnectivityManager): Pair<Network?, ConnectivityManager.NetworkCallback?> {
        var found: Network? = null
        val latch = CountDownLatch(1)
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                found = network
                latch.countDown()
            }
            override fun onUnavailable() {
                latch.countDown()
            }
        }
        return try {
            cm.requestNetwork(req, cb)
            latch.await(5, TimeUnit.SECONDS)
            if (found != null) found to cb else {
                try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {}
                null to null
            }
        } catch (_: Exception) {
            try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {}
            null to null
        }
    }

    private fun downloadText(urlStr: String, net: Network?): String {
        val sep = if (urlStr.contains("?")) "&" else "?"
        val url = URL("$urlStr${sep}t=${System.currentTimeMillis()}")
        val conn = (if (net != null) net.openConnection(url) else url.openConnection()) as HttpURLConnection
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 10000
        conn.readTimeout = 12000
        conn.setRequestProperty("User-Agent", "CineYi-Android")
        conn.setRequestProperty("Cache-Control", "no-cache")
        try {
            val code = conn.responseCode
            if (code != 200) {
                throw RuntimeException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally {
            conn.disconnect()
        }
    }

    fun fetchFromGitHub(onDone: (Boolean, String) -> Unit) {
        Thread({
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            var tempCb: ConnectivityManager.NetworkCallback? = null
            try {
                var net = findValidatedInternetNetwork(cm)
                if (net == null) {
                    val (cellNet, cb) = acquireCellularNetwork(cm)
                    net = cellNet
                    tempCb = cb
                }
                if (net == null) {
                    onDone(false, "No internet network found — connect to home Wi-Fi or turn on mobile data")
                    return@Thread
                }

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
                onDone(false, "Fetch failed (${e.javaClass.simpleName}): ${e.message}")
            } finally {
                tempCb?.let {
                    try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
                }
            }
        }, "CineYi-AshFetch").start()
    }
}
