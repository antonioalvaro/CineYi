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

data class VideoPreset(
    val label: String,
    val yiValue: String,
    val isOpenGate43: Boolean
)

val CINEYI_PRESETS = listOf(
    VideoPreset("2.7K 4:3 24p (Open-Gate)", "1920x1440 24P 4:3", true),
    VideoPreset("2.7K 4:3 30p", "2720x2032 30P 4:3", true),
    VideoPreset("2.7K 16:9 24p", "2720x1520 24P 16:9", false),
    VideoPreset("2.7K 16:9 48p", "2720x1520 48P 16:9", false),
    VideoPreset("2.7K 16:9 60p", "2720x1520 60P 16:9", false),
    VideoPreset("4K 16:9 24p", "3840x2160 24P 16:9", false),
    VideoPreset("1080p 24p", "1920x1080 24P 16:9", false),
    VideoPreset("1080p 48p", "1920x1080 48P 16:9", false),
    VideoPreset("1080p 60p", "1920x1080 60P 16:9", false),
)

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
        fun onBatteryUpdated(percent: Int)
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

                // Start session (msg_id 257)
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
        readJob?.cancel()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        out = null
    }

    fun startViewfinder() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 259).put("token", token))
        }
    }

    fun resetViewfinder() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 260).put("token", token))
            delay(400)
            sendJson(JSONObject().put("msg_id", 259).put("token", token))
        }
    }

    fun setResolution(preset: VideoPreset) {
        if (token == 0) return
        scope.launch {
            // Stop VF, switch resolution, then restart VF cleanly
            sendJson(JSONObject().put("msg_id", 260).put("token", token))
            delay(200)
            sendJson(
                JSONObject()
                    .put("msg_id", 2)
                    .put("token", token)
                    .put("type", "video_resolution")
                    .put("param", preset.yiValue)
            )
            delay(400)
            sendJson(JSONObject().put("msg_id", 259).put("token", token))
        }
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

    fun requestBattery() {
        if (token == 0) return
        scope.launch {
            sendJson(JSONObject().put("msg_id", 13).put("token", token))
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
                257 -> { // Session start response
                    if (rval == 0) {
                        token = json.optInt("param", 1)
                        isConnected = true
                        listener?.onConnectionChanged(true, "Connected (token $token)")
                        // Query current settings & battery, then start RTSP viewfinder
                        sendJson(JSONObject().put("msg_id", 13).put("token", token))
                        sendJson(JSONObject().put("msg_id", 3).put("token", token))
                        delay(150)
                        sendJson(JSONObject().put("msg_id", 259).put("token", token))
                    } else {
                        listener?.onConnectionChanged(false, "Session rejected (rval=$rval)")
                    }
                }
                259 -> { // vf_start ack
                    if (rval == 0) {
                        listener?.onRtspReady()
                    }
                }
                13 -> { // battery response
                    val pct = json.optString("param", "").toIntOrNull()
                    if (pct != null) listener?.onBatteryUpdated(pct)
                }
                3 -> { // all settings
                    val arr = json.optJSONArray("param")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            if (item.has("video_resolution")) {
                                listener?.onResolutionUpdated(item.optString("video_resolution"))
                            }
                        }
                    }
                }
                2 -> { // set_setting ack
                    if (rval == 0 && type == "video_resolution") {
                        listener?.onLog("Resolution updated")
                    }
                }
                513 -> {
                    if (rval == 0) listener?.onRecordingChanged(true)
                }
                514 -> {
                    if (rval == 0) listener?.onRecordingChanged(false)
                }
                7 -> { // async camera notifications
                    when (type) {
                        "streaming_stop" -> listener?.onStreamingStopped()
                        "vf_start", "streaming_start" -> listener?.onRtspReady()
                        "start_video_record" -> listener?.onRecordingChanged(true)
                        "video_record_complete" -> {
                            listener?.onRecordingChanged(false)
                            // Camera automatically restarts VF after recording; do not double-trigger vf_start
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
