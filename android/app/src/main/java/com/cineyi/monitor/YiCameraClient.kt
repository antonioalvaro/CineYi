package com.cineyi.monitor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class VideoPreset(
    val label: String,
    val yiValue: String,
    val isOpenGate43: Boolean,
    val fps: Int
)

val CINEYI_PRESETS = listOf(
    VideoPreset("2.7K 4:3 24fps", "2720x2032 30P 4:3", true, 24),
    VideoPreset("Full 24fps (4000×3008)", "4000x3008 30P 4:3", true, 24),
    VideoPreset("4K 16:9 24p", "3840x2160 24P 16:9", false, 24),
    VideoPreset("4K 16:9 30p", "3840x2160 30P 16:9", false, 30),
    VideoPreset("4K 16:9 48p", "3840x2160 48P 16:9", false, 48),
    VideoPreset("4K 16:9 60p", "3840x2160 60P 16:9", false, 60),
    VideoPreset("2.7K 16:9 24p", "2720x1520 24P 16:9", false, 24),
    VideoPreset("2.7K 16:9 30p", "2720x1520 30P 16:9", false, 30),
    VideoPreset("2.7K 16:9 48p", "2720x1520 48P 16:9", false, 48),
    VideoPreset("2.7K 16:9 60p", "2720x1520 60P 16:9", false, 60),
    VideoPreset("1440P 4:3 24p", "1920x1440 24P 4:3", true, 24),
    VideoPreset("1440P 4:3 30p", "1920x1440 30P 4:3", true, 30),
    VideoPreset("1440P 4:3 48p", "1920x1440 48P 4:3", true, 48),
    VideoPreset("1440P 4:3 60p", "1920x1440 60P 4:3", true, 60),
    VideoPreset("1080p 24p", "1920x1080 24P 16:9", false, 24),
    VideoPreset("1080p 30p", "1920x1080 30P 16:9", false, 30),
    VideoPreset("1080p 48p", "1920x1080 48P 16:9", false, 48),
    VideoPreset("1080p 60p", "1920x1080 60P 16:9", false, 60),
    VideoPreset("1080p 120p", "1920x1080 120P 16:9", false, 120),
    VideoPreset("720p 240p", "1280x720 240P 16:9", false, 240),
)

val YI_QUALITY_OPTIONS = listOf("S.Fine", "Fine", "Normal") // ALL-I / GOP / Lite

enum class ShutterAngle(val label: String) {
    AUTO("AUTO"),
    SLOT_1("SLOW"),
    SLOT_2("STD"),
    SLOT_3("FAST"),
    SLOT_4("CRISP");

    /** Maps to the exact supported Yi 4K+ video_shutter string for NTSC (60Hz) or PAL (50Hz). */
    fun toYiShutter(fps: Int, isPal: Boolean = false): String = when (this) {
        AUTO -> "auto"
        SLOT_1 -> if (isPal) { if (fps <= 25) "1/25s" else "1/50s" } else { if (fps <= 30) "1/30s" else "1/60s" }
        SLOT_2 -> if (isPal) { if (fps <= 25) "1/50s" else "1/100s" } else { if (fps <= 30) "1/60s" else "1/120s" }
        SLOT_3 -> if (isPal) { if (fps <= 25) "1/100s" else "1/200s" } else { if (fps <= 30) "1/120s" else "1/240s" }
        SLOT_4 -> if (isPal) "1/200s" else "1/240s"
    }

    /** True mathematical shutter angle in degrees (360 * fps / denom) for accurate cinema display! */
    fun actualAngleLabel(fps: Int, isPal: Boolean = false): String {
        if (this == AUTO) return "AUTO"
        val yi = toYiShutter(fps, isPal)
        val denom = yi.removePrefix("1/").removeSuffix("s").toFloatOrNull() ?: return label
        val deg = (360f * fps) / denom
        return if (kotlin.math.abs(deg - kotlin.math.round(deg)) < 0.05f) {
            "${kotlin.math.round(deg).toInt()}°"
        } else {
            String.format(java.util.Locale.US, "%.1f°", deg)
        }
    }

    /** Picker display label with exact angle, shutter speed, and 50Hz/60Hz flicker-free badge. */
    fun pickerLabel(fps: Int, isPal: Boolean = false): String {
        if (this == AUTO) return "AUTO"
        val yi = toYiShutter(fps, isPal)
        val degStr = actualAngleLabel(fps, isPal)
        val denom = yi.removePrefix("1/").removeSuffix("s").toIntOrNull() ?: 0
        val flickerTag = when {
            !isPal && (denom == 60 || denom == 120) -> " • 60Hz NTSC"
            isPal && (denom == 50 || denom == 100) -> " • 50Hz PAL"
            else -> ""
        }
        return "$degStr ($yi$flickerTag)"
    }
}

val YI_ISO_OPTIONS = listOf("auto", "100", "200", "400", "800", "1600", "3200", "6400", "12800")
val YI_WB_OPTIONS = listOf("auto", "3000k", "5500k", "6500k", "native")
val YI_EV_OPTIONS = listOf("-2.0", "-1.5", "-1.0", "-0.5", "0", "+0.5", "+1.0", "+1.5", "+2.0")
val YI_MIC_OPTIONS = listOf("high", "low", "mute")

class YiCameraClient(
    private val host: String = "192.168.42.1",
    private val port: Int = 7878
) {
    interface Listener {
        fun onConnectionChanged(connected: Boolean, statusText: String)
        fun onRtspReady()
        fun onStreamingStopped()
        fun onRecordingChanged(recording: Boolean)
        fun onResolutionUpdated(yiValue: String)
        fun onColorProfileUpdated(isHlg: Boolean)
        fun onQualityUpdated(quality: String)
        fun onMicLevelUpdated(micLevel: String)
        fun onFirmwareUpdated(swVersion: String, supported: Boolean)
        fun onExposureUpdated(shutter: String, iso: String, wb: String, ev: String)
        fun onClipRecorded(clipPath: String, fileSize: Long)
        fun onBatteryUpdated(percent: Int)
        fun onStorageUpdated(usedKb: Long, totalKb: Long)
        fun onLog(message: String)
    }

    var listener: Listener? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var socket: Socket? = null
    private var out: OutputStream? = null
    private var readJob: Job? = null
    @Volatile private var token: Int = 0
    @Volatile var isConnected: Boolean = false
        private set
    @Volatile var isPalStandard: Boolean = false
        private set
    @Volatile var swVersion: String = ""
        private set
    val isSupportedFirmware: Boolean
        get() = swVersion.contains("1.4.14") && swVersion.startsWith("Z18", ignoreCase = true)
    @Volatile private var didInit10BitPool: Boolean = false
    @Volatile var autoStartViewfinder: Boolean = false
    @Volatile private var lastKnownRes: String = ""
    @Volatile private var pendingSpaceType: String = ""
    @Volatile private var sdTotalKb: Long = 0L
    @Volatile private var sdFreeKb: Long = 0L
    @Volatile private var gotRtspAfterStop: Boolean = false
    @Volatile private var pendingUploadBytes: ByteArray? = null
    @Volatile private var pendingUploadCallback: ((String) -> Unit)? = null
    @Volatile private var pendingUploadMd5: String = ""
    @Volatile private var pendingUploadRetryRel: Boolean = false
    @Volatile private var dataSocket: Socket? = null

    private fun closeDataSocket() {
        try { dataSocket?.close() } catch (_: Exception) {}
        dataSocket = null
    }

    fun connect() {
        disconnect()
        readJob = scope.launch {
            try {
                listener?.onConnectionChanged(false, "Connecting to $host...")
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 4000)
                s.soTimeout = 0
                socket = s
                out = s.getOutputStream()
                val input = s.getInputStream()

                sendRaw("""{"msg_id":257,"token":0}""")
                readLoop(input)
            } catch (e: Exception) {
                isConnected = false
                listener?.onConnectionChanged(false, "Disconnected: ${e.message ?: "check Yi 5GHz Wi-Fi"}")
            }
        }
    }

    fun disconnect() {
        isConnected = false
        token = 0
        closeDataSocket()
        readJob?.cancel()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        out = null
    }

    fun refreshSettings() {
        if (token == 0 || !isConnected) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 3).put("token", token))
        }
    }

    fun requestStorageSpace() {
        if (token == 0 || !isConnected) return
        pendingSpaceType = "total"
        scope.launch {
            sendJson(JSONObject().put("msg_id", 5).put("token", token).put("type", "total"))
        }
    }

    fun startViewfinder() {
        if (token == 0) return
        scope.launch {
            if (!didInit10BitPool && lastKnownRes.isNotEmpty()) {
                didInit10BitPool = true
                val tmpRes = if (lastKnownRes == "1920x1080 24P 16:9") "1920x1440 24P 4:3" else "1920x1080 24P 16:9"
                listener?.onLog("Auto-init 10-bit VF pool ($lastKnownRes)...")
                sendSetting("video_resolution", tmpRes)
                delay(1300)
                sendSetting("video_resolution", lastKnownRes)
                delay(1200)
            }
            sendJson(JSONObject().put("msg_id", 259).put("token", token))
        }
    }

    fun stopViewfinder() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 260).put("token", token))
        }
    }

    fun setResolution(preset: VideoPreset, shutterAngle: ShutterAngle) {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 260).put("token", token))
            delay(300)
            sendSetting("video_resolution", preset.yiValue)
            // Switching between 4:3 and 16:9 changes sensor ReadoutMode (~900-1100ms)
            delay(1300)
            // Keep shutter angle locked across FPS changes!
            if (shutterAngle != ShutterAngle.AUTO) {
                sendSetting("video_shutter", shutterAngle.toYiShutter(preset.fps, isPalStandard))
                delay(300)
            }
            sendJson(JSONObject().put("msg_id", 259).put("token", token))
        }
    }

    fun setSetting(type: String, value: String) {
        if (token == 0) return
        scope.launch {
            sendSetting(type, value)
        }
    }

    private fun sendSetting(type: String, value: String) {
        sendJson(
            JSONObject()
                .put("msg_id", 2)
                .put("token", token)
                .put("type", type)
                .put("param", value)
        )
    }

    fun startRecording() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 513).put("token", token))
        }
    }

    fun stopRecording() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 514).put("token", token))
        }
    }

    fun uploadAutoexecAndReboot(ashBytes: ByteArray, onStatus: (String) -> Unit) {
        if (token == 0 || !isConnected) {
            onStatus("Not connected to Yi 4K+")
            return
        }
        if (!isSupportedFirmware) {
            onStatus("Blocked: unsupported firmware ($swVersion). Requires Z18V13L_1.4.14.")
            return
        }
        scope.launch {
            try {
                val md5 = MessageDigest.getInstance("MD5")
                    .digest(ashBytes)
                    .joinToString("") { "%02x".format(it) }
                pendingUploadBytes = ashBytes
                pendingUploadMd5 = md5
                pendingUploadRetryRel = true
                pendingUploadCallback = onStatus
                // 1. Stop Wi-Fi viewfinder first (Yi rejects put_file while VF is streaming!)
                onStatus("Registering client IP & opening port 8787...")
                sendJson(JSONObject().put("msg_id", 260).put("token", token))
                delay(400)
                // 2. Register client IP with Ambarella NetCtrl (msg_id 261 -> populates 0x0201c684!)
                val localIp = socket?.localAddress?.hostAddress ?: "192.168.42.10"
                sendJson(
                    JSONObject()
                        .put("msg_id", 261)
                        .put("token", token)
                        .put("type", "TCP")
                        .put("param", localIp)
                )
                delay(200)
                // 3. Open TCP port 8787 data socket BEFORE msg_id 1286!
                closeDataSocket()
                val ds = Socket()
                ds.connect(InetSocketAddress(host, 8787), 5000)
                dataSocket = ds
                delay(150)
                // 4. cd to SD root and issue put_file (msg_id 1286)
                onStatus("Requesting put_file (${ashBytes.size} bytes)...")
                sendJson(JSONObject().put("msg_id", 1283).put("token", token).put("param", "/tmp/fuse_d"))
                delay(150)
                sendJson(
                    JSONObject()
                        .put("msg_id", 1286)
                        .put("token", token)
                        .put("param", "/tmp/fuse_d/autoexec.ash")
                        .put("size", ashBytes.size)
                        .put("md5sum", md5)
                        .put("offset", 0)
                )
            } catch (e: Exception) {
                pendingUploadBytes = null
                closeDataSocket()
                onStatus("Upload init err: ${e.message}")
            }
        }
    }

    fun removeAutoexecAndReboot(onStatus: (String) -> Unit) {
        if (token == 0 || !isConnected) {
            onStatus("Not connected to Yi 4K+")
            return
        }
        scope.launch {
            onStatus("Removing /tmp/fuse_d/autoexec.ash...")
            sendJson(
                JSONObject()
                    .put("msg_id", 1281)
                    .put("token", token)
                    .put("param", "/tmp/fuse_d/autoexec.ash")
            )
            delay(500)
            onStatus("Rebooting camera to stock...")
            sendSetting("dev_reboot", "on")
        }
    }

    private fun sendJson(obj: JSONObject) {
        sendRaw(obj.toString())
    }

    @Synchronized
    private fun sendRaw(json: String) {
        try {
            out?.write(json.toByteArray(Charsets.UTF_8))
            out?.flush()
        } catch (e: Exception) {
            listener?.onLog("TX err: ${e.message}")
        }
    }

    private suspend fun readLoop(input: InputStream) {
        val buf = ByteArray(4096)
        val sb = StringBuilder()
        var depth = 0
        var inString = false
        var escape = false

        while (scope.isActive) {
            val n = input.read(buf)
            if (n <= 0) break
            val chunk = String(buf, 0, n, Charsets.UTF_8)
            for (ch in chunk) {
                if (depth > 0 || ch == '{') {
                    sb.append(ch)
                    if (escape) {
                        escape = false
                    } else if (ch == '\\' && inString) {
                        escape = true
                    } else if (ch == '"') {
                        inString = !inString
                    } else if (!inString) {
                        if (ch == '{') depth++
                        else if (ch == '}') {
                            depth--
                            if (depth == 0) {
                                handleMessage(sb.toString())
                                sb.setLength(0)
                            }
                        }
                    }
                }
            }
        }
        isConnected = false
        listener?.onConnectionChanged(false, "Camera disconnected")
    }

    private suspend fun handleMessage(raw: String) {
        try {
            val json = JSONObject(raw)
            val msgId = json.optInt("msg_id", -1)
            val rval = json.optInt("rval", 0)
            val type = json.optString("type", "")

            when (msgId) {
                257 -> {
                    if (rval == 0) {
                        token = json.optInt("param", 1)
                        isConnected = true
                        didInit10BitPool = false
                        listener?.onConnectionChanged(true, "Connected (syncing clock & 10-bit VF...)")
                        // Space out initial commands so Yi's ComposeCmdFromLinx never drops msg_id 3!
                        scope.launch {
                            sendJson(JSONObject().put("msg_id", 3).put("token", token))
                            delay(200)
                            sendJson(JSONObject().put("msg_id", 13).put("token", token))
                            delay(200)
                            val nowClock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                            sendSetting("camera_clock", nowClock)
                            delay(250)
                            requestStorageSpace()
                        }
                    } else {
                        listener?.onConnectionChanged(false, "Session rejected ($rval)")
                    }
                }
                259 -> {
                    if (rval == 0) {
                        listener?.onRtspReady()
                    } else if (rval == -21) {
                        // Camera still finishing sensor mode switch -> retry vf_start cleanly
                        listener?.onLog("VF busy (-21) -> retrying...")
                        scope.launch {
                            delay(900)
                            if (isConnected && token != 0) {
                                sendJson(JSONObject().put("msg_id", 259).put("token", token))
                            }
                        }
                    }
                }
                13 -> {
                    val pct = json.optString("param", "").toIntOrNull()
                    if (pct != null) listener?.onBatteryUpdated(pct)
                }
                5 -> {
                    val kb = json.optLong("param", -1L)
                    if (rval == 0 && kb >= 0L) {
                        if (pendingSpaceType == "total") {
                            sdTotalKb = kb
                            pendingSpaceType = "free"
                            scope.launch {
                                delay(120)
                                sendJson(JSONObject().put("msg_id", 5).put("token", token).put("type", "free"))
                            }
                        } else if (pendingSpaceType == "free") {
                            sdFreeKb = kb
                            pendingSpaceType = ""
                            if (sdTotalKb > 0L) {
                                val used = (sdTotalKb - sdFreeKb).coerceAtLeast(0L)
                                listener?.onStorageUpdated(used, sdTotalKb)
                            }
                        }
                    }
                }
                3 -> {
                    val arr = json.optJSONArray("param")
                    if (arr != null) {
                        var res = ""
                        var shutter = "auto"
                        var iso = "auto"
                        var wb = "auto"
                        var ev = "0"
                        var appStatus = ""
                        var flatColor = "flat"
                        var quality = "S.Fine"
                        var micLevel = "high"
                        var fw = ""
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            if (item.has("video_resolution")) res = item.optString("video_resolution")
                            if (item.has("video_shutter")) shutter = item.optString("video_shutter")
                            if (item.has("iq_video_iso")) iso = item.optString("iq_video_iso")
                            if (item.has("iq_video_wb")) wb = item.optString("iq_video_wb")
                            if (item.has("iq_video_ev")) ev = item.optString("iq_video_ev")
                            if (item.has("app_status")) appStatus = item.optString("app_status")
                            if (item.has("video_flat_color")) flatColor = item.optString("video_flat_color")
                            if (item.has("video_quality")) quality = item.optString("video_quality")
                            if (item.has("mic_level")) micLevel = item.optString("mic_level")
                            if (item.has("sw_version")) fw = item.optString("sw_version")
                            if (item.has("video_standard")) isPalStandard = item.optString("video_standard").equals("PAL", ignoreCase = true)
                        }
                        if (fw.isNotEmpty()) {
                            swVersion = fw
                            listener?.onFirmwareUpdated(fw, isSupportedFirmware)
                        }
                        if (res.isNotEmpty()) {
                            lastKnownRes = res
                            listener?.onResolutionUpdated(res)
                        }
                        listener?.onColorProfileUpdated(flatColor.equals("yi", ignoreCase = true))
                        listener?.onQualityUpdated(quality)
                        listener?.onMicLevelUpdated(micLevel)
                        listener?.onExposureUpdated(shutter, iso, wb, ev)

                        // Auto-init 10-bit standby DRAM pool before starting Wi-Fi VF (msg_id 259):
                        // only when autoStartViewfinder is enabled; in Remote Mode keep VF off!
                        if (!didInit10BitPool && autoStartViewfinder) {
                            didInit10BitPool = true
                            scope.launch {
                                if (appStatus != "record" && res.isNotEmpty()) {
                                    val tmpRes = if (res == "1920x1080 24P 16:9") "1920x1440 24P 4:3" else "1920x1080 24P 16:9"
                                    listener?.onLog("Auto-init 10-bit VF pool ($res)...")
                                    sendSetting("video_resolution", tmpRes)
                                    delay(1300)
                                    sendSetting("video_resolution", res)
                                    delay(1200)
                                }
                                sendJson(JSONObject().put("msg_id", 259).put("token", token))
                            }
                        } else if (!autoStartViewfinder && appStatus != "record") {
                            scope.launch {
                                delay(200)
                                sendJson(JSONObject().put("msg_id", 260).put("token", token))
                            }
                        }
                    }
                }
                2 -> {
                    if (rval == 0) listener?.onLog("Set $type OK")
                    else listener?.onLog("Set $type err=$rval")
                }
                513 -> {
                    listener?.onLog("REC start rval=$rval")
                    if (rval == 0) listener?.onRecordingChanged(true)
                }
                514 -> {
                    listener?.onLog("REC stop rval=$rval")
                    if (rval == 0) listener?.onRecordingChanged(false)
                }
                1286 -> {
                    val data = pendingUploadBytes
                    val cb = pendingUploadCallback
                    if (rval == 0 && data != null) {
                        scope.launch {
                            try {
                                val ds = dataSocket ?: Socket().also {
                                    it.connect(InetSocketAddress(host, 8787), 5000)
                                    dataSocket = it
                                }
                                cb?.invoke("Streaming ${data.size} bytes over port 8787...")
                                val os = ds.getOutputStream()
                                os.write(data)
                                os.flush()
                            } catch (e: Exception) {
                                pendingUploadBytes = null
                                closeDataSocket()
                                cb?.invoke("Data port 8787 err: ${e.message}")
                            }
                        }
                    } else if (rval == -25 && data != null && pendingUploadRetryRel) {
                        // Retry with relative filename after cd /tmp/fuse_d
                        pendingUploadRetryRel = false
                        cb?.invoke("Retrying put_file with relative path...")
                        scope.launch {
                            delay(200)
                            sendJson(
                                JSONObject()
                                    .put("msg_id", 1286)
                                    .put("token", token)
                                    .put("param", "autoexec.ash")
                                    .put("size", data.size)
                                    .put("md5sum", pendingUploadMd5)
                                    .put("offset", 0)
                            )
                        }
                    } else {
                        pendingUploadBytes = null
                        closeDataSocket()
                        cb?.invoke("put_file rejected (rval=$rval)")
                    }
                }
                7 -> {
                    when (type) {
                        "put_file_complete" -> {
                            pendingUploadBytes = null
                            closeDataSocket()
                            val cb = pendingUploadCallback
                            pendingUploadCallback = null
                            cb?.invoke("Upload complete! Rebooting Yi 4K+...")
                            scope.launch {
                                delay(350)
                                sendSetting("dev_reboot", "on")
                            }
                        }
                        "put_file_fail" -> {
                            pendingUploadBytes = null
                            closeDataSocket()
                            val cb = pendingUploadCallback
                            pendingUploadCallback = null
                            cb?.invoke("Upload failed on camera (MD5 mismatch or SD full)")
                        }
                        "streaming_stop" -> listener?.onStreamingStopped()
                        "vf_start", "streaming_start" -> {
                            gotRtspAfterStop = true
                            listener?.onRtspReady()
                        }
                        "start_video_record" -> listener?.onRecordingChanged(true)
                        "video_record_complete" -> {
                            gotRtspAfterStop = false
                            listener?.onRecordingChanged(false)
                            val path = json.optString("param", "")
                            val size = json.optLong("msize", 0L)
                            if (path.isNotEmpty()) listener?.onClipRecorded(path, size)
                            // Only re-request standby VF if camera didn't already send vf_start
                            scope.launch {
                                delay(1200)
                                if (isConnected && token != 0 && !gotRtspAfterStop) {
                                    sendJson(JSONObject().put("msg_id", 259).put("token", token))
                                }
                            }
                        }
                        "battery" -> {
                            val pct = json.optString("param", "").toIntOrNull()
                            if (pct != null) listener?.onBatteryUpdated(pct)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            listener?.onLog("Parse err: ${e.message}")
        }
    }
}
