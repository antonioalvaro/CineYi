package com.cineyi.monitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class MainActivity : AppCompatActivity(), YiCameraClient.Listener {

    private lateinit var playerView: PlayerView
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var statusText: TextView
    private lateinit var batteryText: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnResolution: Button
    private lateinit var btnCrop: Button
    private lateinit var btnReconnect: Button

    private val yiClient = YiCameraClient()
    private var player: ExoPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isRecording = false
    private var recSeconds = 0
    private var currentPreset: VideoPreset = CINEYI_PRESETS.first()
    private var useRtpTcp = false
    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private val debugLog = ArrayDeque<String>()

    private val startRtspRunnable = Runnable {
        if (yiClient.isConnected) startRtspStream()
    }

    private fun logDebug(msg: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        if (debugLog.size >= 40) debugLog.removeFirst()
        debugLog.addLast("[$ts] $msg")
    }

    private val recTimerRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                recSeconds++
                val mm = recSeconds / 60
                val ss = recSeconds % 60
                btnRecord.text = String.format("STOP\n%02d:%02d", mm, ss)
                mainHandler.postDelayed(this, 1000)
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        playerView = findViewById(R.id.playerView)
        cropOverlay = findViewById(R.id.cropOverlay)
        statusText = findViewById(R.id.statusText)
        batteryText = findViewById(R.id.batteryText)
        btnRecord = findViewById(R.id.btnRecord)
        btnResolution = findViewById(R.id.btnResolution)
        btnCrop = findViewById(R.id.btnCrop)
        btnReconnect = findViewById(R.id.btnReconnect)

        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        playerView.useController = false

        btnResolution.text = currentPreset.label
        btnCrop.text = cropOverlay.cropMode.label

        btnRecord.setOnClickListener {
            if (isRecording) yiClient.stopRecording() else yiClient.startRecording()
        }

        btnResolution.setOnClickListener { showResolutionPicker() }

        btnCrop.setOnClickListener {
            cropOverlay.cropMode = cropOverlay.cropMode.next()
            btnCrop.text = cropOverlay.cropMode.label
        }

        btnReconnect.setOnClickListener {
            stopRtspPlayer()
            yiClient.connect()
        }

        // Tap status bar to copy full debug log to clipboard
        statusText.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("CineYi Debug Log", debugLog.joinToString("\n")))
            Toast.makeText(this, "Copied debug log (${debugLog.size} lines)", Toast.LENGTH_SHORT).show()
        }

        yiClient.listener = this
        bindToWifiNetwork()
        initPlayer()
        mainHandler.postDelayed({ yiClient.connect() }, 300)
    }

    private fun bindToWifiNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        // Immediately bind to any active Wi-Fi network (critical on MIUI/Android when Yi Wi-Fi has no internet)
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

    @OptIn(UnstableApi::class)
    private fun initPlayer() {
        // Ultra-low-latency live monitor settings:
        // 1) Minimal buffer (0ms start, 50ms min, 100ms max)
        // 2) Disable audio track so ExoPlayer never delays video frames waiting for A/V sync
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(50, 100, 0, 0)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val trackSelector = DefaultTrackSelector(this).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
        }

        player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .build().also { exo ->
                playerView.player = exo
                exo.addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            cropOverlay.videoAspectRatio =
                                (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val detail = error.cause?.message ?: error.errorCodeName
                        useRtpTcp = !useRtpTcp
                        val proto = if (useRtpTcp) "TCP" else "UDP"
                        val line = "RTSP err: $detail -> retry ($proto)"
                        logDebug(line)
                        statusText.text = line
                        // Recreate player cleanly; if HEVC decoder got stale [10,0] SDP after rec, reset VF on camera!
                        releasePlayer()
                        mainHandler.removeCallbacks(startRtspRunnable)
                        if (detail.contains("Decoder init failed", ignoreCase = true) && !isRecording) {
                            logDebug("Resetting camera VF (260->259) to flush stale HEVC SDP")
                            yiClient.resetViewfinder()
                        } else {
                            mainHandler.postDelayed({
                                if (yiClient.isConnected) {
                                    initPlayer()
                                    startRtspStream()
                                }
                            }, 1000)
                        }
                    }
                })
            }
    }

    private fun releasePlayer() {
        playerView.player = null
        player?.release()
        player = null
    }

    @OptIn(UnstableApi::class)
    private fun startRtspStream() {
        if (player == null) initPlayer()
        val exo = player ?: return
        exo.stop()
        exo.clearMediaItems()
        val mediaItem = MediaItem.Builder()
            .setUri("rtsp://192.168.42.1/live")
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(40)
                    .setMinOffsetMs(0)
                    .setMaxOffsetMs(150)
                    .setMinPlaybackSpeed(1.0f)
                    .setMaxPlaybackSpeed(1.25f)
                    .build()
            )
            .build()
        val mediaSource = RtspMediaSource.Factory()
            .setForceUseRtpTcp(useRtpTcp)
            .setTimeoutMs(6000)
            .createMediaSource(mediaItem)
        exo.setMediaSource(mediaSource)
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun stopRtspPlayer() {
        mainHandler.removeCallbacks(startRtspRunnable)
        player?.stop()
        player?.clearMediaItems()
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
                // Auto-enable 16:9 guide on 4:3 open-gate modes
                if (chosen.isOpenGate43 && cropOverlay.cropMode == CropMode.OFF) {
                    cropOverlay.cropMode = CropMode.SHADED_16_9
                    btnCrop.text = cropOverlay.cropMode.label
                }
                stopRtspPlayer()
                yiClient.setResolution(chosen)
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
            statusText.text = if (isRecording) "REC • ${currentPreset.label}" else "LIVE • ${currentPreset.label}"
            // Debounce multiple streaming_start / vf_start events and let SPS/PPS settle
            mainHandler.removeCallbacks(startRtspRunnable)
            mainHandler.postDelayed(startRtspRunnable, 700)
        }
    }

    override fun onRecordingChanged(recording: Boolean) {
        runOnUiThread {
            isRecording = recording
            mainHandler.removeCallbacks(recTimerRunnable)
            if (recording) {
                recSeconds = 0
                btnRecord.setBackgroundColor(Color.parseColor("#DC2626"))
                btnRecord.text = "STOP\n00:00"
                mainHandler.postDelayed(recTimerRunnable, 1000)
            } else {
                btnRecord.setBackgroundColor(Color.parseColor("#991B1B"))
                btnRecord.text = "REC"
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

    override fun onBatteryUpdated(percent: Int) {
        runOnUiThread {
            batteryText.text = "BAT $percent%"
        }
    }

    override fun onLog(message: String) {
        runOnUiThread { statusText.text = message }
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

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(recTimerRunnable)
        mainHandler.removeCallbacks(startRtspRunnable)
        wifiNetworkCallback?.let {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        yiClient.disconnect()
        releasePlayer()
    }
}
