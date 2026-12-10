package com.cineyi.monitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity(), YiCameraClient.Listener {

    private lateinit var glMonitorView: GlVideoMonitorView
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var statusText: TextView
    private lateinit var batteryText: TextView
    private lateinit var recTimerBanner: TextView
    private lateinit var clipCountText: TextView
    private lateinit var btnLog: TextView
    private lateinit var streamSpecsText: TextView

    // Left sidebar
    private lateinit var btnResolution: Button
    private lateinit var btnCrop: Button
    private lateinit var btnLook: Button
    private lateinit var btnReconnect: Button

    // Right sidebar
    private lateinit var btnRecord: Button
    private lateinit var btnShutter: Button
    private lateinit var btnIso: Button
    private lateinit var btnWb: Button
    private lateinit var btnEv: Button

    private val yiClient = YiCameraClient()
    private lateinit var clipLogger: ClipMetadataLogger
    private val rtspPlayer = RtspMediaCodecPlayer()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var useTcpRtsp = false

    private var isRecording = false
    private var recSeconds = 0
    private var currentPreset: VideoPreset = CINEYI_PRESETS.first()
    private var currentShutterAngle: ShutterAngle = ShutterAngle.AUTO
    private var currentShutterYi: String = "auto"
    private var currentIso: String = "auto"
    private var currentWb: String = "auto"
    private var currentEv: String = "0"

    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val debugLog = ArrayDeque<String>()
    private val logFile: File by lazy {
        val dir = getExternalFilesDir(null) ?: filesDir
        File(dir, "cineyi_debug.log")
    }

    private val startRtspRunnable = Runnable {
        if (yiClient.isConnected) startRtspStream()
    }

    @Synchronized
    private fun logDebug(msg: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        val line = "[$ts] $msg"
        if (debugLog.size >= 80) debugLog.removeFirst()
        debugLog.addLast(line)
        try {
            logFile.appendText(line + "\n")
        } catch (_: Exception) {}
    }

    private fun showLogDialog() {
        val text = synchronized(this) { debugLog.joinToString("\n") }
        AlertDialog.Builder(this)
            .setTitle("CineYi Debug Log (${debugLog.size} lines)")
            .setMessage(if (text.isBlank()) "(empty)" else text)
            .setPositiveButton("Copy") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("CineYi Debug Log", text))
                Toast.makeText(this, "Copied ${debugLog.size} lines", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private val recTimerRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                recSeconds++
                val mm = recSeconds / 60
                val ss = recSeconds % 60
                recTimerBanner.text = String.format("● REC %02d:%02d", mm, ss)
                mainHandler.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        clipLogger = ClipMetadataLogger(this)

        glMonitorView = findViewById(R.id.glMonitorView)
        cropOverlay = findViewById(R.id.cropOverlay)
        statusText = findViewById(R.id.statusText)
        batteryText = findViewById(R.id.batteryText)
        recTimerBanner = findViewById(R.id.recTimerBanner)
        clipCountText = findViewById(R.id.clipCountText)
        btnLog = findViewById(R.id.btnLog)
        streamSpecsText = findViewById(R.id.streamSpecsText)
        try { logFile.writeText("=== CineYi Session Start ===\n") } catch (_: Exception) {}

        btnResolution = findViewById(R.id.btnResolution)
        btnCrop = findViewById(R.id.btnCrop)
        btnLook = findViewById(R.id.btnLook)
        btnReconnect = findViewById(R.id.btnReconnect)

        btnRecord = findViewById(R.id.btnRecord)
        btnShutter = findViewById(R.id.btnShutter)
        btnIso = findViewById(R.id.btnIso)
        btnWb = findViewById(R.id.btnWb)
        btnEv = findViewById(R.id.btnEv)

        btnResolution.text = currentPreset.label
        btnCrop.text = cropOverlay.cropMode.label
        btnLook.text = glMonitorView.monitorLook.label
        clipCountText.text = "CLIPS: ${clipLogger.countExisting()}"

        // Left sidebar handlers
        btnResolution.setOnClickListener { showResolutionPicker() }
        btnCrop.setOnClickListener {
            cropOverlay.cropMode = cropOverlay.cropMode.next()
            btnCrop.text = cropOverlay.cropMode.label
        }
        btnLook.setOnClickListener {
            glMonitorView.monitorLook = glMonitorView.monitorLook.next()
            btnLook.text = glMonitorView.monitorLook.label
        }
        btnReconnect.setOnClickListener {
            stopRtspPlayer()
            yiClient.connect()
        }

        // Right sidebar handlers
        btnRecord.setOnClickListener {
            logDebug("UI: tap ${if (isRecording) "STOP" else "REC"} (connected=${yiClient.isConnected})")
            if (isRecording) yiClient.stopRecording() else yiClient.startRecording()
        }
        btnShutter.setOnClickListener { showShutterPicker() }
        btnIso.setOnClickListener { showIsoPicker() }
        btnWb.setOnClickListener { showWbPicker() }
        btnEv.setOnClickListener { showEvPicker() }

        // Open scrollable debug log dialog with 1-tap Copy
        btnLog.setOnClickListener { showLogDialog() }
        statusText.setOnClickListener { showLogDialog() }

        yiClient.listener = this
        bindToWifiNetwork()
        acquireLowLatencyWifiLock()
        initRtspPlayer()

        glMonitorView.onLog = { msg -> logDebug(msg) }
        glMonitorView.onSurfaceReady = { _ ->
            if (yiClient.isConnected) {
                mainHandler.removeCallbacks(startRtspRunnable)
                mainHandler.postDelayed(startRtspRunnable, 200)
            }
        }

        mainHandler.postDelayed({ yiClient.connect() }, 300)
    }

    private fun acquireLowLatencyWifiLock() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "CineYi:LowLatency").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun bindToWifiNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        for (net in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(net)
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                cm.bindProcessToNetwork(net)
                break
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
            }
        }
        wifiNetworkCallback = cb
        try { cm.registerNetworkCallback(req, cb) } catch (_: Exception) {}
    }

    private fun initRtspPlayer() {
        rtspPlayer.listener = object : RtspMediaCodecPlayer.Listener {
            override fun onPlaying(info: String) {
                runOnUiThread {
                    logDebug("HW Playing: $info (rec=$isRecording)")
                    statusText.text = if (isRecording) "REC • ${currentPreset.label} ($info)" else "LIVE • ${currentPreset.label} ($info)"
                }
            }

            override fun onVideoSizeChanged(width: Int, height: Int) {
                val ar = width.toFloat() / height.toFloat()
                runOnUiThread {
                    glMonitorView.setBufferSize(width, height)
                    glMonitorView.videoAspectRatio = ar
                    cropOverlay.videoAspectRatio = ar
                    logDebug("Video: ${width}x${height}")
                }
            }

            override fun onStreamStats(codec: String, width: Int, height: Int, fps: Float, bitrateKbps: Int, transport: String) {
                val brStr = if (bitrateKbps >= 1000) String.format("%.2f Mbps", bitrateKbps / 1000f) else "$bitrateKbps kbps"
                val line = String.format("%s • %dx%d • %.1f fps • %s • %s", codec, width, height, fps, brStr, transport)
                runOnUiThread {
                    streamSpecsText.text = line
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    useTcpRtsp = !useTcpRtsp
                    logDebug("RTSP err: $message -> retry (${if (useTcpRtsp) "TCP" else "UDP"})")
                    statusText.text = "RTSP retrying..."
                    mainHandler.removeCallbacks(startRtspRunnable)
                    mainHandler.postDelayed(startRtspRunnable, 800)
                }
            }

            override fun onLog(message: String) {
                runOnUiThread { logDebug(message) }
            }
        }
    }

    private fun startRtspStream() {
        val surface = glMonitorView.getVideoSurface() ?: return
        rtspPlayer.start("rtsp://192.168.42.1/live", surface, preferTcp = useTcpRtsp)
    }

    private fun stopRtspPlayer() {
        mainHandler.removeCallbacks(startRtspRunnable)
        rtspPlayer.stop()
        streamSpecsText.text = "STREAM: --"
    }

    private fun showResolutionPicker() {
        val labels = CINEYI_PRESETS.map { it.label }.toTypedArray()
        val checked = CINEYI_PRESETS.indexOfFirst { it.yiValue == currentPreset.yiValue }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Resolution & Frame Rate")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val chosen = CINEYI_PRESETS[which]
                currentPreset = chosen
                btnResolution.text = chosen.label
                if (chosen.isOpenGate43 && cropOverlay.cropMode == CropMode.OFF) {
                    cropOverlay.cropMode = CropMode.SHADED_16_9
                    btnCrop.text = cropOverlay.cropMode.label
                }
                if (currentShutterAngle != ShutterAngle.AUTO) {
                    currentShutterYi = currentShutterAngle.toYiShutter(chosen.fps, yiClient.isPalStandard)
                    btnShutter.text = "${currentShutterAngle.label}\n$currentShutterYi"
                }
                stopRtspPlayer()
                yiClient.setResolution(chosen, currentShutterAngle)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showShutterPicker() {
        val angles = ShutterAngle.entries
        val isPal = yiClient.isPalStandard
        val labels = angles.map { a ->
            if (a == ShutterAngle.AUTO) "AUTO"
            else "${a.label} (${a.toYiShutter(currentPreset.fps, isPal)} @ ${currentPreset.fps}p)"
        }.toTypedArray()
        val checked = angles.indexOf(currentShutterAngle).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Shutter Angle (${currentPreset.fps}p ${if (isPal) "PAL" else "NTSC"})")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val chosen = angles[which]
                currentShutterAngle = chosen
                currentShutterYi = chosen.toYiShutter(currentPreset.fps, isPal)
                btnShutter.text = if (chosen == ShutterAngle.AUTO) "SHUTTER\nAUTO" else "${chosen.label}\n$currentShutterYi"
                yiClient.setSetting("video_shutter", currentShutterYi)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showIsoPicker() {
        val labels = YI_ISO_OPTIONS.map { if (it == "auto") "AUTO" else "ISO $it" }.toTypedArray()
        val checked = YI_ISO_OPTIONS.indexOf(currentIso).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("ISO")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                currentIso = YI_ISO_OPTIONS[which]
                btnIso.text = "ISO\n${currentIso.uppercase()}"
                yiClient.setSetting("iq_video_iso", currentIso)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWbPicker() {
        val labels = YI_WB_OPTIONS.map { it.uppercase() }.toTypedArray()
        val checked = YI_WB_OPTIONS.indexOf(currentWb).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("White Balance")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                currentWb = YI_WB_OPTIONS[which]
                btnWb.text = "WB\n${currentWb.uppercase()}"
                yiClient.setSetting("iq_video_wb", currentWb)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showEvPicker() {
        val labels = YI_EV_OPTIONS.map { "EV $it" }.toTypedArray()
        val checked = YI_EV_OPTIONS.indexOf(currentEv).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Exposure Compensation")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                currentEv = YI_EV_OPTIONS[which]
                btnEv.text = "EV $currentEv"
                yiClient.setSetting("iq_video_ev", currentEv)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onConnectionChanged(connected: Boolean, statusText: String) {
        runOnUiThread {
            logDebug("CONN: $statusText")
            this.statusText.text = statusText
            this.statusText.setTextColor(if (connected) Color.parseColor("#6EE7B7") else Color.parseColor("#FCA5A5"))
        }
    }

    override fun onStreamingStopped() {
        runOnUiThread {
            logDebug("CAM: streaming_stop")
            stopRtspPlayer()
            statusText.text = "Switching stream..."
        }
    }

    override fun onRtspReady() {
        runOnUiThread {
            logDebug("CAM: rtsp_ready (rec=$isRecording)")
            mainHandler.removeCallbacks(startRtspRunnable)
            mainHandler.postDelayed(startRtspRunnable, 500)
        }
    }

    override fun onRecordingChanged(recording: Boolean) {
        runOnUiThread {
            isRecording = recording
            cropOverlay.isRecording = recording
            mainHandler.removeCallbacks(recTimerRunnable)
            if (recording) {
                recSeconds = 0
                btnRecord.setBackgroundColor(Color.parseColor("#DC2626"))
                btnRecord.text = "STOP"
                recTimerBanner.text = "● REC 00:00"
                recTimerBanner.visibility = View.VISIBLE
                mainHandler.postDelayed(recTimerRunnable, 1000)
            } else {
                btnRecord.setBackgroundColor(Color.parseColor("#991B1B"))
                btnRecord.text = "REC"
                recTimerBanner.visibility = View.GONE
            }
        }
    }

    override fun onResolutionUpdated(yiValue: String) {
        runOnUiThread {
            val match = CINEYI_PRESETS.find { it.yiValue == yiValue }
            if (match != null) {
                currentPreset = match
                btnResolution.text = match.label
            } else {
                btnResolution.text = yiValue
            }
        }
    }

    override fun onExposureUpdated(shutter: String, iso: String, wb: String, ev: String) {
        runOnUiThread {
            currentShutterYi = shutter
            currentIso = iso
            currentWb = wb
            currentEv = ev
            btnShutter.text = if (shutter == "auto") "SHUTTER\nAUTO" else "SHUTTER\n$shutter"
            btnIso.text = "ISO\n${iso.uppercase()}"
            btnWb.text = "WB\n${wb.uppercase()}"
            btnEv.text = "EV $ev"
        }
    }

    override fun onClipRecorded(clipPath: String, fileSize: Long) {
        val rec = clipLogger.appendClip(
            rawPath = clipPath,
            sizeBytes = fileSize,
            durationSec = recSeconds,
            preset = currentPreset,
            shutterAngle = currentShutterAngle.label,
            shutterYi = currentShutterYi,
            iso = currentIso,
            wb = currentWb,
            ev = currentEv
        )
        runOnUiThread {
            clipCountText.text = "CLIPS: ${clipLogger.countExisting()}"
            logDebug("LOGGED: ${rec.clipName} -> ${rec.suggestedName}")
            Toast.makeText(this, "Saved meta: ${rec.clipName}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onBatteryUpdated(percent: Int) {
        runOnUiThread {
            batteryText.text = "BAT $percent%"
        }
    }

    override fun onLog(message: String) {
        runOnUiThread {
            logDebug(message)
            statusText.text = message
        }
    }

    private fun hideSystemUI() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
    }

    override fun onResume() {
        super.onResume()
        glMonitorView.onResume()
    }

    override fun onPause() {
        super.onPause()
        glMonitorView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(recTimerRunnable)
        mainHandler.removeCallbacks(startRtspRunnable)
        wifiNetworkCallback?.let {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        try { wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
        yiClient.disconnect()
        rtspPlayer.stop()
        glMonitorView.releaseSurface()
    }
}
