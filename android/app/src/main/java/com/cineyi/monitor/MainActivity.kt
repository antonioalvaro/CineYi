package com.cineyi.monitor

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PatternMatcher
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File

class MainActivity : AppCompatActivity(), YiCameraClient.Listener {

    private lateinit var glMonitorView: GlVideoMonitorView
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var statusText: TextView
    private lateinit var batteryText: TextView
    private lateinit var recTimerBanner: TextView
    private lateinit var clipCountText: TextView
    private lateinit var btnController: TextView
    private lateinit var btnLog: TextView
    private lateinit var streamSpecsText: TextView
    private lateinit var remoteDashboard: LinearLayout
    private lateinit var remoteTimecodeText: TextView
    private lateinit var remoteStateBadge: TextView
    private lateinit var remoteResChip: TextView
    private lateinit var remoteClipsChip: TextView

    // Top / Left floating pills
    private lateinit var btnLogo: ImageView
    private lateinit var btnResolution: TextView
    private lateinit var btnColorProfile: TextView
    private lateinit var btnMic: TextView
    private lateinit var btnCrop: TextView
    private lateinit var btnDesqueeze: TextView
    private lateinit var btnLook: TextView
    private lateinit var btnFalseColor: TextView
    private lateinit var btnPreview: TextView
    private lateinit var btnWav: TextView
    private lateinit var btnWifi: TextView
    private lateinit var btnReconnect: TextView

    // Right floating pills
    private lateinit var btnRecord: TextView
    private lateinit var btnShutter: TextView
    private lateinit var btnIso: TextView
    private lateinit var btnWb: TextView
    private lateinit var btnEv: TextView

    private val yiClient = YiCameraClient()
    private lateinit var clipLogger: ClipMetadataLogger
    private lateinit var controllerMapper: ControllerMapper
    private lateinit var wavRecorder: SyncedWavRecorder
    private lateinit var ashUpdater: AshUpdater
    private val rtspPlayer = RtspMediaCodecPlayer()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var useTcpRtsp = false

    private var isRecording = false
    private var isHlgProfile = false
    private var currentMicLevel = "high"
    private var wavRecEnabled = false
    private var previewEnabled = true
    private var desqueeze133 = false
    private var falseColorEnabled = false
    private var recSeconds = 0
    private var yiWifiCallback: ConnectivityManager.NetworkCallback? = null
    private var currentPreset: VideoPreset = CINEYI_PRESETS.first()
    private var currentShutterAngle: ShutterAngle = ShutterAngle.AUTO
    private var currentShutterYi: String = "auto"
    private var currentIso: String = "auto"
    private var currentWb: String = "auto"
    private var currentEv: String = "0"
    private var learningAction: CineAction? = null
    private var learningDialog: AlertDialog? = null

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

    private fun showModManagerDialog() {
        val stable = ashUpdater.getStable()
        val beta = ashUpdater.getBeta()
        if (yiClient.isConnected && yiClient.swVersion.isEmpty()) {
            yiClient.refreshSettings()
        }
        val fwLine = when {
            !yiClient.isConnected -> "Camera: Not connected"
            yiClient.swVersion.isEmpty() -> "Camera FW: Reading... (tap again in 1s)"
            yiClient.isSupportedFirmware -> "Camera FW: ${yiClient.swVersion.take(14)} ✓ (Supported)"
            else -> "⚠ UNSUPPORTED FW: ${yiClient.swVersion} (Requires Z18V13L_1.4.14)"
        }
        val items = arrayOf(
            "1. Fetch Latest Stable & Beta from GitHub",
            "2. Install Stable → Yi & Reboot (${if (stable.exists) stable.version else "Not fetched"})",
            "3. Install Beta → Yi & Reboot (${if (beta.exists) beta.version else "Not fetched"})",
            "4. Restore Stock (Remove autoexec.ash & Reboot)"
        )

        AlertDialog.Builder(this)
            .setTitle("CineYi Mod Manager\n$fwLine")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        Toast.makeText(this, "Fetching from GitHub...", Toast.LENGTH_SHORT).show()
                        ashUpdater.fetchFromGitHub { ok, msg ->
                            runOnUiThread {
                                logDebug("MOD: $msg")
                                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                                if (ok) showModManagerDialog()
                            }
                        }
                    }
                    1 -> installCachedChannel(stable)
                    2 -> installCachedChannel(beta)
                    3 -> {
                        if (!yiClient.isConnected) {
                            Toast.makeText(this, "Connect to Yi 4K+ Wi-Fi first", Toast.LENGTH_SHORT).show()
                        } else {
                            stopRtspPlayer()
                            yiClient.removeAutoexecAndReboot { msg ->
                                runOnUiThread {
                                    logDebug("MOD: $msg")
                                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun installCachedChannel(ch: CachedModChannel) {
        if (!ch.exists) {
            Toast.makeText(this, "Tap 'Fetch Latest Stable & Beta from GitHub' first", Toast.LENGTH_LONG).show()
            return
        }
        if (!yiClient.isConnected) {
            Toast.makeText(this, "Connect to Yi 4K+ Wi-Fi first", Toast.LENGTH_SHORT).show()
            return
        }
        if (!yiClient.isSupportedFirmware) {
            AlertDialog.Builder(this)
                .setTitle("Unsupported Firmware")
                .setMessage("Detected: ${yiClient.swVersion}\n\nCineYi RAM patches require Yi 4K+ firmware Z18V13L_1.4.14. Installation blocked for safety.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        stopRtspPlayer()
        val bytes = ch.file.readBytes()
        yiClient.uploadAutoexecAndReboot(bytes) { msg ->
            runOnUiThread {
                logDebug("MOD: $msg")
                statusText.text = msg
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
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
                val hh = recSeconds / 3600
                val mm = (recSeconds % 3600) / 60
                val ss = recSeconds % 60
                recTimerBanner.text = String.format("● REC %02d:%02d", recSeconds / 60, ss)
                remoteTimecodeText.text = String.format("%02d:%02d:%02d", hh, mm, ss)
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
        controllerMapper = ControllerMapper(this)
        wavRecorder = SyncedWavRecorder(this)
        ashUpdater = AshUpdater(this)

        glMonitorView = findViewById(R.id.glMonitorView)
        cropOverlay = findViewById(R.id.cropOverlay)
        statusText = findViewById(R.id.statusText)
        batteryText = findViewById(R.id.batteryText)
        recTimerBanner = findViewById(R.id.recTimerBanner)
        clipCountText = findViewById(R.id.clipCountText)
        btnController = findViewById(R.id.btnController)
        btnLog = findViewById(R.id.btnLog)
        streamSpecsText = findViewById(R.id.streamSpecsText)
        remoteDashboard = findViewById(R.id.remoteDashboard)
        remoteTimecodeText = findViewById(R.id.remoteTimecodeText)
        remoteStateBadge = findViewById(R.id.remoteStateBadge)
        remoteResChip = findViewById(R.id.remoteResChip)
        remoteClipsChip = findViewById(R.id.remoteClipsChip)
        try { logFile.writeText("=== CineYi Session Start ===\n") } catch (_: Exception) {}

        btnLogo = findViewById(R.id.btnLogo)
        btnResolution = findViewById(R.id.btnResolution)
        btnColorProfile = findViewById(R.id.btnColorProfile)
        btnMic = findViewById(R.id.btnMic)
        btnCrop = findViewById(R.id.btnCrop)
        btnDesqueeze = findViewById(R.id.btnDesqueeze)
        btnLook = findViewById(R.id.btnLook)
        btnFalseColor = findViewById(R.id.btnFalseColor)
        btnPreview = findViewById(R.id.btnPreview)
        btnWav = findViewById(R.id.btnWav)
        btnWifi = findViewById(R.id.btnWifi)
        btnReconnect = findViewById(R.id.btnReconnect)

        btnRecord = findViewById(R.id.btnRecord)
        btnShutter = findViewById(R.id.btnShutter)
        btnIso = findViewById(R.id.btnIso)
        btnWb = findViewById(R.id.btnWb)
        btnEv = findViewById(R.id.btnEv)

        btnResolution.text = currentPreset.label
        remoteResChip.text = currentPreset.label
        applyFrameMask(FrameMask.ZOOM_16_9)
        updateLookUi()
        val existingClips = clipLogger.countExisting()
        clipCountText.text = "CLIPS\n$existingClips"
        remoteClipsChip.text = "CLIPS: $existingClips"

        // Left / Top handlers
        btnLogo.setOnClickListener {
            if (isRecording) {
                Toast.makeText(this, "Stop recording before opening Mod Manager", Toast.LENGTH_SHORT).show()
            } else {
                showModManagerDialog()
            }
        }
        btnResolution.setOnClickListener { showResolutionPicker() }
        btnColorProfile.setOnClickListener {
            isHlgProfile = !isHlgProfile
            updateColorProfileUi()
            yiClient.setSetting("video_flat_color", if (isHlgProfile) "yi" else "flat")
        }
        btnMic.setOnClickListener { cycleMicLevel() }
        btnWav.setOnClickListener { toggleWavRec() }
        btnWav.setOnLongClickListener {
            showWavSettingsMenu()
            true
        }
        btnCrop.setOnClickListener {
            applyFrameMask(cropOverlay.frameMask.next())
        }
        btnCrop.setOnLongClickListener {
            showMaskPicker()
            true
        }
        btnDesqueeze.setOnClickListener {
            desqueeze133 = !desqueeze133
            glMonitorView.desqueeze133 = desqueeze133
            cropOverlay.desqueeze133 = desqueeze133
            btnDesqueeze.setBackgroundResource(if (desqueeze133) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
            btnDesqueeze.setTextColor(if (desqueeze133) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
        }
        btnLook.setOnClickListener {
            glMonitorView.monitorLook = glMonitorView.monitorLook.next()
            updateLookUi()
        }
        btnFalseColor.setOnClickListener {
            falseColorEnabled = !falseColorEnabled
            glMonitorView.falseColorEnabled = falseColorEnabled
            cropOverlay.showFalseColorLegend = falseColorEnabled
            btnFalseColor.text = if (falseColorEnabled) "FC ON" else "FC OFF"
            btnFalseColor.setBackgroundResource(if (falseColorEnabled) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
            btnFalseColor.setTextColor(if (falseColorEnabled) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
        }
        btnPreview.setOnClickListener { togglePreviewMode() }
        btnWifi.setOnClickListener { connectToYiWifi() }
        btnReconnect.setOnClickListener {
            stopRtspPlayer()
            yiClient.connect()
        }

        // Right sidebar handlers
        btnRecord.setOnClickListener {
            logDebug("UI: tap ${if (isRecording) "STOP" else "REC"} (connected=${yiClient.isConnected})")
            if (isRecording) yiClient.stopRecording() else yiClient.startRecording()
        }
        btnShutter.setOnClickListener { if (!isRecording) showShutterPicker() }
        btnIso.setOnClickListener { if (!isRecording) cycleIso() }
        btnWb.setOnClickListener { if (!isRecording) cycleWb() }
        btnEv.setOnClickListener { if (!isRecording) cycleEv() }

        // Open Joy-Con / Controller mapping submenu & debug log viewer
        btnController.setOnClickListener {
            if (isRecording) {
                Toast.makeText(this, "Stop recording before remapping controller", Toast.LENGTH_SHORT).show()
            } else {
                showControllerMenu()
            }
        }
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

    private fun applyFrameMask(mask: FrameMask) {
        cropOverlay.frameMask = mask
        glMonitorView.zoomTargetAspect = if (mask.zoomToFill) mask.aspect else 0f
        btnCrop.text = mask.label
    }

    private fun showMaskPicker() {
        val masks = FrameMask.entries
        val labels = masks.map { it.label.replace("\n", " ") }.toTypedArray()
        val checked = masks.indexOf(cropOverlay.frameMask).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Framing Mask")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                applyFrameMask(masks[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateColorProfileUi() {
        btnColorProfile.text = if (isHlgProfile) "HLG" else "LOG"
        btnColorProfile.setTextColor(if (isHlgProfile) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A"))
    }

    private fun cycleMicLevel() {
        val idx = YI_MIC_OPTIONS.indexOf(currentMicLevel)
        currentMicLevel = YI_MIC_OPTIONS[(idx + 1) % YI_MIC_OPTIONS.size]
        updateMicUi()
        yiClient.setSetting("mic_level", currentMicLevel)
    }

    private fun updateMicUi() {
        val label = when (currentMicLevel.lowercase()) {
            "high" -> "MIC HI"
            "low" -> "MIC LO"
            else -> "MIC OFF"
        }
        btnMic.text = label
        btnMic.setTextColor(if (currentMicLevel == "mute") Color.parseColor("#FCA5A5") else Color.parseColor("#E5E7EB"))
    }

    private fun toggleWavRec() {
        if (!wavRecEnabled) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
                return
            }
            wavRecEnabled = true
        } else {
            wavRecEnabled = false
            wavRecorder.stop()
        }
        updateWavUi()
    }

    private fun showWavSettingsMenu() {
        val devices = wavRecorder.listInputDevices()
        val curDevLabel = devices.firstOrNull { it.first == wavRecorder.preferredDeviceId }?.second ?: "Auto"
        val items = arrayOf(
            "Input Mic: $curDevLabel",
            "Processing: ${wavRecorder.processing.label}",
            "Channels: ${if (wavRecorder.isStereo) "Stereo (2ch)" else "Mono (1ch)"}",
            "Sample Rate: ${wavRecorder.sampleRate / 1000} kHz"
        )
        AlertDialog.Builder(this)
            .setTitle("WAV Recorder Settings (Long-press WAV)")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val labels = devices.map { it.second }.toTypedArray()
                        val checked = devices.indexOfFirst { it.first == wavRecorder.preferredDeviceId }.coerceAtLeast(0)
                        AlertDialog.Builder(this)
                            .setTitle("Select Input Mic")
                            .setSingleChoiceItems(labels, checked) { d, i ->
                                wavRecorder.preferredDeviceId = devices[i].first
                                d.dismiss()
                                showWavSettingsMenu()
                            }
                            .setNegativeButton("Back") { _, _ -> showWavSettingsMenu() }
                            .show()
                    }
                    1 -> {
                        val procs = WavAudioProcessing.entries
                        val labels = procs.map { it.label }.toTypedArray()
                        val checked = procs.indexOf(wavRecorder.processing).coerceAtLeast(0)
                        AlertDialog.Builder(this)
                            .setTitle("Audio Processing")
                            .setSingleChoiceItems(labels, checked) { d, i ->
                                wavRecorder.processing = procs[i]
                                d.dismiss()
                                showWavSettingsMenu()
                            }
                            .setNegativeButton("Back") { _, _ -> showWavSettingsMenu() }
                            .show()
                    }
                    2 -> {
                        wavRecorder.isStereo = !wavRecorder.isStereo
                        showWavSettingsMenu()
                    }
                    3 -> {
                        wavRecorder.sampleRate = if (wavRecorder.sampleRate == 48000) 44100 else 48000
                        showWavSettingsMenu()
                    }
                }
            }
            .setPositiveButton("Done", null)
            .show()
    }

    private fun updateWavUi() {
        btnWav.text = if (wavRecEnabled) "WAV ON" else "WAV OFF"
        btnWav.setBackgroundResource(if (wavRecEnabled) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnWav.setTextColor(if (wavRecEnabled) Color.parseColor("#FDE68A") else Color.parseColor("#9CA3AF"))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            wavRecEnabled = true
            updateWavUi()
            Toast.makeText(this, "Synced 48kHz WAV REC enabled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateLookUi() {
        val look = glMonitorView.monitorLook
        btnLook.text = look.label
        val is709 = (look == MonitorLook.REC709)
        btnLook.setBackgroundResource(if (is709) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnLook.setTextColor(if (is709) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
    }

    private fun togglePreviewMode() {
        previewEnabled = !previewEnabled
        if (previewEnabled) {
            btnPreview.text = "FEED\nON"
            btnPreview.setTextColor(Color.parseColor("#6EE7B7"))
            glMonitorView.visibility = View.VISIBLE
            cropOverlay.showReticle = true
            remoteDashboard.visibility = View.GONE
            if (yiClient.isConnected) {
                yiClient.startViewfinder()
                mainHandler.removeCallbacks(startRtspRunnable)
                mainHandler.postDelayed(startRtspRunnable, 500)
            }
        } else {
            btnPreview.text = "FEED\nOFF"
            btnPreview.setTextColor(Color.parseColor("#FCA5A5"))
            stopRtspPlayer()
            if (yiClient.isConnected && !isRecording) {
                yiClient.stopViewfinder()
            }
            glMonitorView.visibility = View.INVISIBLE
            cropOverlay.showReticle = false
            remoteDashboard.visibility = View.VISIBLE
            streamSpecsText.text = "REMOTE MODE • PREVIEW OFF"
        }
    }

    private fun connectToYiWifi() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                yiWifiCallback?.let {
                    try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
                }
                val specifier = WifiNetworkSpecifier.Builder()
                    .setSsidPattern(PatternMatcher("YDXJ_", PatternMatcher.PATTERN_PREFIX))
                    .setWpa2Passphrase("1234567890")
                    .build()
                val req = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifier)
                    .build()
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        cm.bindProcessToNetwork(network)
                        runOnUiThread {
                            logDebug("WI-FI: Joined Yi 5GHz AP!")
                            statusText.text = "Yi Wi-Fi joined, connecting..."
                            mainHandler.postDelayed({ yiClient.connect() }, 500)
                        }
                    }

                    override fun onUnavailable() {
                        runOnUiThread {
                            logDebug("WI-FI: Yi AP cancelled/unavailable")
                            Toast.makeText(this@MainActivity, "Yi Wi-Fi not found", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                yiWifiCallback = cb
                logDebug("WI-FI: Requesting YDXJ_* AP...")
                cm.requestNetwork(req, cb)
            } catch (e: Exception) {
                logDebug("WI-FI err: ${e.message}")
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        } else {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    private fun startRtspStream() {
        if (!previewEnabled) return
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
                remoteResChip.text = chosen.label
                if (chosen.isOpenGate43 && cropOverlay.frameMask == FrameMask.OFF) {
                    applyFrameMask(FrameMask.ZOOM_16_9)
                }
                if (currentShutterAngle != ShutterAngle.AUTO) {
                    val isPal = yiClient.isPalStandard
                    currentShutterYi = currentShutterAngle.toYiShutter(chosen.fps, isPal)
                    btnShutter.text = "${currentShutterAngle.actualAngleLabel(chosen.fps, isPal)}\n$currentShutterYi"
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
        val labels = angles.map { it.pickerLabel(currentPreset.fps, isPal) }.toTypedArray()
        val checked = angles.indexOf(currentShutterAngle).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Shutter Angle (${currentPreset.fps}p ${if (isPal) "PAL 50Hz" else "NTSC 60Hz"})")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val chosen = angles[which]
                currentShutterAngle = chosen
                currentShutterYi = chosen.toYiShutter(currentPreset.fps, isPal)
                btnShutter.text = if (chosen == ShutterAngle.AUTO) "SHUTTER\nAUTO" else "${chosen.actualAngleLabel(currentPreset.fps, isPal)}\n$currentShutterYi"
                yiClient.setSetting("video_shutter", currentShutterYi)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun cycleShutter() {
        val angles = ShutterAngle.entries
        val isPal = yiClient.isPalStandard
        val idx = angles.indexOf(currentShutterAngle)
        val chosen = angles[(idx + 1) % angles.size]
        currentShutterAngle = chosen
        currentShutterYi = chosen.toYiShutter(currentPreset.fps, isPal)
        btnShutter.text = if (chosen == ShutterAngle.AUTO) "SHUTTER\nAUTO" else "${chosen.actualAngleLabel(currentPreset.fps, isPal)}\n$currentShutterYi"
        yiClient.setSetting("video_shutter", currentShutterYi)
    }

    private fun stepIso(delta: Int) {
        val idx = YI_ISO_OPTIONS.indexOf(currentIso).coerceAtLeast(0)
        val next = (idx + delta).coerceIn(0, YI_ISO_OPTIONS.lastIndex)
        if (next != idx) {
            currentIso = YI_ISO_OPTIONS[next]
            btnIso.text = "ISO\n${currentIso.uppercase()}"
            yiClient.setSetting("iq_video_iso", currentIso)
        }
    }

    private fun stepEv(delta: Int) {
        val idx = YI_EV_OPTIONS.indexOf(currentEv).coerceAtLeast(0)
        val next = (idx + delta).coerceIn(0, YI_EV_OPTIONS.lastIndex)
        if (next != idx) {
            currentEv = YI_EV_OPTIONS[next]
            btnEv.text = "EV\n$currentEv"
            yiClient.setSetting("iq_video_ev", currentEv)
        }
    }

    private fun executeAction(action: CineAction) {
        if (isRecording && !action.allowWhileRecording) return
        logDebug("PAD: ${action.label}")
        when (action) {
            CineAction.REC_TOGGLE -> btnRecord.performClick()
            CineAction.LUT_TOGGLE -> btnLook.performClick()
            CineAction.FC_TOGGLE -> btnFalseColor.performClick()
            CineAction.MASK_NEXT -> btnCrop.performClick()
            CineAction.DESQUEEZE_TOGGLE -> btnDesqueeze.performClick()
            CineAction.FEED_TOGGLE -> btnPreview.performClick()
            CineAction.SHUTTER_NEXT -> cycleShutter()
            CineAction.ISO_UP -> stepIso(+1)
            CineAction.ISO_DOWN -> stepIso(-1)
            CineAction.WB_NEXT -> cycleWb()
            CineAction.EV_UP -> stepEv(+1)
            CineAction.EV_DOWN -> stepEv(-1)
        }
    }

    private fun showControllerMenu() {
        val actions = CineAction.entries
        val items = actions.map { a ->
            val bound = controllerMapper.formatBinding(controllerMapper.getBinding(a))
            "${a.label}   [$bound]"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Joy-Con / Controller Mapping")
            .setItems(items) { _, which ->
                showLearnInputDialog(actions[which])
            }
            .setNeutralButton("Reset All") { _, _ ->
                controllerMapper.clearAll()
                Toast.makeText(this, "Cleared all controller mappings", Toast.LENGTH_SHORT).show()
                showControllerMenu()
            }
            .setNegativeButton("Done", null)
            .show()
    }

    private fun finishLearnBinding(action: CineAction, inputId: String) {
        learningAction = null
        val dlg = learningDialog
        learningDialog = null
        controllerMapper.setBinding(action, inputId)
        val pretty = controllerMapper.formatBinding(inputId)
        logDebug("PAD bind: ${action.label} = $pretty")
        Toast.makeText(this, "${action.label} → $pretty", Toast.LENGTH_SHORT).show()
        dlg?.dismiss()
        showControllerMenu()
    }

    private fun showLearnInputDialog(action: CineAction) {
        val current = controllerMapper.formatBinding(controllerMapper.getBinding(action))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Assign: ${action.label}")
            .setMessage("Current: $current\n\nPress any Joy-Con button or push the analog stick in a direction now...")
            .setNeutralButton("Clear") { _, _ ->
                learningAction = null
                learningDialog = null
                controllerMapper.setBinding(action, null)
                Toast.makeText(this, "Cleared ${action.label}", Toast.LENGTH_SHORT).show()
                showControllerMenu()
            }
            .setNegativeButton("Cancel") { _, _ ->
                learningAction = null
                learningDialog = null
                showControllerMenu()
            }
            .create()

        learningAction = action
        learningDialog = dialog
        dialog.setOnDismissListener {
            if (learningDialog === dialog) {
                learningAction = null
                learningDialog = null
            }
        }

        dialog.setOnKeyListener { _, _, event ->
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val id = controllerMapper.extractKeyInput(event)
                if (id != null) {
                    finishLearnBinding(action, id)
                    return@setOnKeyListener true
                }
            }
            false
        }

        // Capture analog stick / D-pad hat directly via dialog Window.Callback so focus never misses it!
        dialog.setOnShowListener {
            val win = dialog.window ?: return@setOnShowListener
            val origCb = win.callback
            win.callback = object : android.view.Window.Callback by origCb {
                override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                    val first = controllerMapper.extractMotionInputs(event).firstOrNull()
                    if (first != null) {
                        finishLearnBinding(action, first)
                        return true
                    }
                    return origCb.dispatchGenericMotionEvent(event)
                }
            }
        }
        dialog.show()
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        val la = learningAction
        if (la != null) {
            val first = controllerMapper.extractMotionInputs(ev).firstOrNull()
            if (first != null) {
                finishLearnBinding(la, first)
                return true
            }
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount == 0) {
            val id = controllerMapper.extractKeyInput(event)
            if (id != null) {
                val action = controllerMapper.findActionForInput(id)
                if (action != null) {
                    executeAction(action)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val hits = controllerMapper.extractMotionInputs(event)
        var handled = false
        for (id in hits) {
            val action = controllerMapper.findActionForInput(id)
            if (action != null) {
                executeAction(action)
                handled = true
            }
        }
        return if (handled) true else super.onGenericMotionEvent(event)
    }

    private fun cycleIso() {
        val idx = YI_ISO_OPTIONS.indexOf(currentIso)
        currentIso = YI_ISO_OPTIONS[(idx + 1) % YI_ISO_OPTIONS.size]
        btnIso.text = "ISO\n${currentIso.uppercase()}"
        yiClient.setSetting("iq_video_iso", currentIso)
    }

    private fun cycleWb() {
        val idx = YI_WB_OPTIONS.indexOf(currentWb)
        currentWb = YI_WB_OPTIONS[(idx + 1) % YI_WB_OPTIONS.size]
        btnWb.text = "WB\n${currentWb.uppercase()}"
        yiClient.setSetting("iq_video_wb", currentWb)
    }

    private fun cycleEv() {
        val idx = YI_EV_OPTIONS.indexOf(currentEv)
        currentEv = YI_EV_OPTIONS[(idx + 1) % YI_EV_OPTIONS.size]
        btnEv.text = "EV\n$currentEv"
        yiClient.setSetting("iq_video_ev", currentEv)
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
            val recAlpha = if (recording) 0.38f else 1.0f
            btnIso.alpha = recAlpha
            btnWb.alpha = recAlpha
            btnEv.alpha = recAlpha
            btnShutter.alpha = recAlpha
            btnController.alpha = recAlpha
            mainHandler.removeCallbacks(recTimerRunnable)
            if (recording) {
                recSeconds = 0
                if (wavRecEnabled) wavRecorder.start { msg -> runOnUiThread { logDebug(msg) } }
                btnRecord.setBackgroundResource(R.drawable.bg_rec_active)
                btnRecord.text = ""
                recTimerBanner.text = "● REC 00:00"
                recTimerBanner.visibility = View.VISIBLE
                remoteTimecodeText.text = "00:00:00"
                remoteStateBadge.text = "REC"
                remoteStateBadge.setTextColor(Color.parseColor("#EF4444"))
                mainHandler.postDelayed(recTimerRunnable, 1000)
            } else {
                wavRecorder.stop()
                btnRecord.setBackgroundResource(R.drawable.bg_rec_idle)
                btnRecord.text = "REC"
                recTimerBanner.visibility = View.GONE
                remoteTimecodeText.text = "00:00:00"
                remoteStateBadge.text = "STBY"
                remoteStateBadge.setTextColor(Color.parseColor("#9CA3AF"))
            }
        }
    }

    override fun onResolutionUpdated(yiValue: String) {
        runOnUiThread {
            val match = CINEYI_PRESETS.find { it.yiValue == yiValue }
            if (match != null) {
                currentPreset = match
                btnResolution.text = match.label
                remoteResChip.text = match.label
            } else {
                btnResolution.text = yiValue
                remoteResChip.text = yiValue
            }
        }
    }

    override fun onColorProfileUpdated(isHlg: Boolean) {
        runOnUiThread {
            isHlgProfile = isHlg
            updateColorProfileUi()
        }
    }

    override fun onMicLevelUpdated(micLevel: String) {
        runOnUiThread {
            currentMicLevel = micLevel
            updateMicUi()
        }
    }

    override fun onFirmwareUpdated(swVersion: String, supported: Boolean) {
        runOnUiThread {
            logDebug("FW: $swVersion (supported=$supported)")
            if (!supported) {
                Toast.makeText(this, "⚠ Unsupported FW: $swVersion (needs Z18V13L_1.4.14)", Toast.LENGTH_LONG).show()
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
            btnEv.text = "EV\n$ev"
        }
    }

    override fun onClipRecorded(clipPath: String, fileSize: Long) {
        val rec = clipLogger.appendClip(
            rawPath = clipPath,
            sizeBytes = fileSize,
            durationSec = recSeconds,
            preset = currentPreset,
            colorProfile = if (isHlgProfile) "HLG" else "Apple Log",
            shutterAngle = currentShutterAngle.actualAngleLabel(currentPreset.fps, yiClient.isPalStandard),
            shutterYi = currentShutterYi,
            iso = currentIso,
            wb = currentWb,
            ev = currentEv
        )
        val wavName = if (wavRecEnabled) wavRecorder.renameLastToClip(rec.clipName, rec.suggestedName) else null
        runOnUiThread {
            val count = clipLogger.countExisting()
            clipCountText.text = "CLIPS\n$count"
            remoteClipsChip.text = "CLIPS: $count"
            val extra = if (wavName != null) " + $wavName" else ""
            logDebug("LOGGED: ${rec.clipName} -> ${rec.suggestedName}$extra")
            Toast.makeText(this, "Saved: ${rec.clipName}$extra", Toast.LENGTH_SHORT).show()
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
        yiWifiCallback?.let {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        try { wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
        yiClient.disconnect()
        wavRecorder.stop()
        rtspPlayer.stop()
        glMonitorView.releaseSurface()
    }
}
