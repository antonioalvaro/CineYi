package com.cineyi.monitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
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
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IVLCVout
import org.videolan.libvlc.util.VLCVideoLayout

class MainActivity : AppCompatActivity(), YiCameraClient.Listener {

    private lateinit var vlcVideoLayout: VLCVideoLayout
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var statusText: TextView
    private lateinit var batteryText: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnResolution: Button
    private lateinit var btnCrop: Button
    private lateinit var btnReconnect: Button

    private val yiClient = YiCameraClient()
    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isRecording = false
    private var recSeconds = 0
    private var currentPreset: VideoPreset = CINEYI_PRESETS.first()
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        hideSystemUI()

        vlcVideoLayout = findViewById(R.id.vlcVideoLayout)
        cropOverlay = findViewById(R.id.cropOverlay)
        statusText = findViewById(R.id.statusText)
        batteryText = findViewById(R.id.batteryText)
        btnRecord = findViewById(R.id.btnRecord)
        btnResolution = findViewById(R.id.btnResolution)
        btnCrop = findViewById(R.id.btnCrop)
        btnReconnect = findViewById(R.id.btnReconnect)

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
        initVlc()
        mainHandler.postDelayed({ yiClient.connect() }, 300)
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

    private fun initVlc() {
        val options = arrayListOf(
            "--network-caching=80",
            "--live-caching=80",
            "--clock-jitter=0",
            "--clock-synchro=0",
            "--no-audio",
            "--drop-late-frames",
            "--skip-frames",
            "--rtsp-frame-buffer-size=100000"
        )
        libVlc = LibVLC(this, options)
        mediaPlayer = MediaPlayer(libVlc).apply {
            // Use TextureView (true) so CropOverlayView composites cleanly above video on MIUI/Poco
            attachViews(vlcVideoLayout, null, false, true)
            videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
            vlcVout.addCallback(object : IVLCVout.Callback {
                override fun onSurfacesCreated(vlcVout: IVLCVout?) {}
                override fun onSurfacesDestroyed(vlcVout: IVLCVout?) {}
            })
            setEventListener { event ->
                when (event.type) {
                    MediaPlayer.Event.Vout -> {
                        val track = currentVideoTrack
                        if (track != null && track.width > 0 && track.height > 0) {
                            runOnUiThread {
                                cropOverlay.videoAspectRatio = track.width.toFloat() / track.height.toFloat()
                                logDebug("VLC video: ${track.width}x${track.height}")
                            }
                        }
                    }
                    MediaPlayer.Event.Playing -> {
                        runOnUiThread {
                            logDebug("VLC Playing (rec=$isRecording)")
                            statusText.text = if (isRecording) "REC • ${currentPreset.label}" else "LIVE • ${currentPreset.label}"
                        }
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        runOnUiThread {
                            logDebug("VLC EncounteredError -> retrying in 1s")
                            statusText.text = "RTSP retrying..."
                            mainHandler.removeCallbacks(startRtspRunnable)
                            mainHandler.postDelayed(startRtspRunnable, 1000)
                        }
                    }
                }
            }
        }
    }

    private fun startRtspStream() {
        val vlc = libVlc ?: return
        val mp = mediaPlayer ?: return
        mp.stop()
        val media = Media(vlc, Uri.parse("rtsp://192.168.42.1/live")).apply {
            // Software avcodec decodes 640x480 10-bit HEVC & H.264 in <2ms on SD732G with zero MediaCodec black-screen/reorder lag
            setHWDecoderEnabled(false, false)
            addOption(":avcodec-fast")
            addOption(":network-caching=80")
            addOption(":live-caching=80")
            addOption(":clock-jitter=0")
            addOption(":clock-synchro=0")
            addOption(":no-audio")
        }
        mp.media = media
        media.release()
        mp.play()
        logDebug("VLC play() -> rtsp://192.168.42.1/live")
    }

    private fun stopRtspPlayer() {
        mainHandler.removeCallbacks(startRtspRunnable)
        mediaPlayer?.stop()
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
            mainHandler.removeCallbacks(startRtspRunnable)
            mainHandler.postDelayed(startRtspRunnable, 500)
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

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(recTimerRunnable)
        mainHandler.removeCallbacks(startRtspRunnable)
        wifiNetworkCallback?.let {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
        }
        yiClient.disconnect()
        mediaPlayer?.stop()
        mediaPlayer?.detachViews()
        mediaPlayer?.release()
        libVlc?.release()
    }
}
