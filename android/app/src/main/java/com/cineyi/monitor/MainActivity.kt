package com.cineyi.monitor

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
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
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.net.Uri
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity(), YiCameraClient.Listener {

    // Shared video stage (reparented between portrait & landscape without destroying GL surface!)
    private lateinit var videoStage: FrameLayout
    private lateinit var portraitVideoSlot: FrameLayout
    private lateinit var landscapeVideoSlot: FrameLayout
    private lateinit var glMonitorView: GlVideoMonitorView
    private lateinit var cropOverlay: CropOverlayView

    // Root containers
    private lateinit var portraitRoot: LinearLayout
    private lateinit var landscapeRoot: FrameLayout
    private lateinit var settingsOverlay: LinearLayout

    // Portrait views
    private lateinit var pBtnLogo: ImageView
    private lateinit var pBtnWifi: TextView
    private lateinit var pBtnConn: TextView
    private lateinit var pBatteryText: TextView
    private lateinit var pBtnSettings: ImageView
    private lateinit var pRemoteHeroCard: LinearLayout
    private lateinit var pTimecodeText: TextView
    private lateinit var pStateBadge: TextView
    private lateinit var pResChip: TextView
    private lateinit var pProfileChip: TextView
    private lateinit var pQualityChip: TextView
    private lateinit var pClipsChip: TextView
    private lateinit var pPreviewBox: FrameLayout
    private lateinit var pPreviewTimecode: TextView
    private lateinit var pPreviewBadge: TextView
    private lateinit var pPreviewSpecs: TextView
    private lateinit var pBtnExpandLandscape: ImageView
    private lateinit var pPreviewResChip: TextView
    private lateinit var pPreviewClipsChip: TextView
    private lateinit var pBtnFeed: TextView
    private lateinit var pBtnLut: TextView
    private lateinit var pBtnMask: TextView
    private lateinit var pBtnDesqueeze: TextView
    private lateinit var pBtnFc: TextView
    private lateinit var pBtnWav: TextView
    private lateinit var pBtnMic: TextView
    private lateinit var pBtnFocusZoom: TextView
    private lateinit var pCardShutter: LinearLayout
    private lateinit var pCardIso: LinearLayout
    private lateinit var pCardWb: LinearLayout
    private lateinit var pCardEv: LinearLayout
    private lateinit var pValShutter: TextView
    private lateinit var pValIso: TextView
    private lateinit var pValWb: TextView
    private lateinit var pValEv: TextView
    private lateinit var pBtnRecord: TextView
    private lateinit var pRecCaption: TextView
    private lateinit var pStatusFooter: TextView

    // Landscape views
    private lateinit var statusText: TextView
    private lateinit var batteryText: TextView
    private lateinit var recTimerBanner: TextView
    private lateinit var clipCountText: TextView
    private lateinit var streamSpecsText: TextView
    private lateinit var remoteDashboard: LinearLayout
    private lateinit var remoteTimecodeText: TextView
    private lateinit var remoteStateBadge: TextView
    private lateinit var remoteResChip: TextView
    private lateinit var remoteClipsChip: TextView
    private lateinit var btnLogo: ImageView
    private lateinit var btnResolution: TextView
    private lateinit var btnColorProfile: TextView
    private lateinit var btnCrop: TextView
    private lateinit var btnDesqueeze: TextView
    private lateinit var btnLook: TextView
    private lateinit var btnFalseColor: TextView
    private lateinit var btnFocusZoom: TextView
    private lateinit var btnPreview: TextView
    private lateinit var btnWifi: TextView
    private lateinit var btnReconnect: TextView
    private lateinit var btnLandscapeSettings: ImageView
    private lateinit var btnExitLandscape: TextView
    private lateinit var btnRecord: TextView
    private lateinit var btnShutter: TextView
    private lateinit var btnIso: TextView
    private lateinit var btnWb: TextView
    private lateinit var btnEv: TextView

    // Settings views
    private lateinit var btnSettingsBack: ImageView
    private lateinit var rowSettingsWifi: LinearLayout
    private lateinit var settingsConnBadge: TextView
    private lateinit var switchAutoReconnect: SwitchCompat
    private lateinit var switchStartPreview: SwitchCompat
    private lateinit var rowSettingsResolution: LinearLayout
    private lateinit var valSettingsResolution: TextView
    private lateinit var rowSettingsFramerate: LinearLayout
    private lateinit var valSettingsFramerate: TextView
    private lateinit var rowSettingsColorProfile: LinearLayout
    private lateinit var valSettingsColorProfile: TextView
    private lateinit var rowSettingsMic: LinearLayout
    private lateinit var valSettingsMic: TextView
    private lateinit var rowSettingsCodec: LinearLayout
    private lateinit var valSettingsCodec: TextView
    private lateinit var valSettingsBitrateRecap: TextView
    private lateinit var rowSettingsTeleConverter: LinearLayout
    private lateinit var valSettingsTeleConverter: TextView
    private lateinit var switchLiveFeed: SwitchCompat
    private lateinit var rowSettingsGuides: LinearLayout
    private lateinit var valSettingsGuides: TextView
    private lateinit var switchFalseColor: SwitchCompat
    private lateinit var switchKeepAwake: SwitchCompat
    private lateinit var switchWavRec: SwitchCompat
    private lateinit var rowSettingsWavSetup: LinearLayout
    private lateinit var valSettingsWavSetup: TextView
    private lateinit var rowSettingsController: LinearLayout
    private lateinit var rowSettingsModManager: LinearLayout
    private lateinit var rowSettingsDebugLog: LinearLayout
    private lateinit var rowSettingsCameraLog: LinearLayout
    private lateinit var rowSettingsGallery: LinearLayout
    private lateinit var valSettingsStorage: TextView
    private lateinit var progressSettingsStorage: ProgressBar
    private lateinit var valSettingsFirmware: TextView
    private lateinit var rowSettingsAppUpdate: LinearLayout
    private lateinit var valSettingsAppVersion: TextView

    // Gallery views
    private lateinit var galleryOverlay: LinearLayout
    private lateinit var btnGalleryBack: ImageView
    private lateinit var btnGalleryRefresh: TextView
    private lateinit var galleryPlayerBox: LinearLayout
    private lateinit var galleryVideoView: VideoView
    private lateinit var galleryThumbImage: ImageView
    private lateinit var btnGalleryPlayOverlay: TextView
    private lateinit var galleryPlayerStatus: TextView
    private lateinit var galleryNowPlayingText: TextView
    private lateinit var btnGalleryDownloadCurrent: TextView
    private lateinit var btnGalleryClosePlayer: TextView
    private lateinit var galleryStatusText: TextView
    private lateinit var galleryListContainer: LinearLayout

    private val galleryClient = YiGalleryClient()
    private var currentGalleryItem: YiMediaItem? = null

    private lateinit var prefs: SharedPreferences
    private val yiClient = YiCameraClient()
    private lateinit var clipLogger: ClipMetadataLogger
    private lateinit var controllerMapper: ControllerMapper
    private lateinit var wavRecorder: SyncedWavRecorder
    private lateinit var ashUpdater: AshUpdater
    private lateinit var appUpdater: AppUpdater
    private val rtspPlayer = RtspMediaCodecPlayer()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var useTcpRtsp = false
    private var suppressSwitchCallbacks = false

    private var isRecording = false
    private var isHlgProfile = false
    private var currentQuality = "S.Fine" // S.Fine=ALL-I, Fine=GOP, Normal=Lite
    private var currentMicLevel = "high"
    private var wavRecEnabled = false
    private var previewEnabled = false
    private var autoReconnect = true
    private var keepScreenAwake = true
    private var desqueeze133 = false
    private var falseColorEnabled = false
    private var focusZoomEnabled = false
    private var teleConverterStep = 0 // 0=1.0x, 1=1.5x, 2=2.0x
    private var warnedLowBattery = false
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
        if (yiClient.isConnected && previewEnabled) startRtspStream()
    }

    private val autoReconnectRunnable = Runnable {
        if (autoReconnect && !yiClient.isConnected) {
            yiClient.connect()
        }
    }

    @Synchronized
    private fun logDebug(msg: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date())
        val line = "[$ts] $msg"
        if (debugLog.size >= 80) debugLog.removeFirst()
        debugLog.addLast(line)
        try { logFile.appendText(line + "\n") } catch (_: Exception) {}
    }

    private val recTimerRunnable = object : Runnable {
        override fun run() {
            if (isRecording) {
                recSeconds++
                val hh = recSeconds / 3600
                val mm = (recSeconds % 3600) / 60
                val ss = recSeconds % 60
                val tc = String.format(Locale.US, "%02d:%02d:%02d:00", hh, mm, ss)
                recTimerBanner.text = String.format(Locale.US, "● REC %02d:%02d", recSeconds / 60, ss)
                pTimecodeText.text = tc
                pPreviewTimecode.text = tc
                remoteTimecodeText.text = tc
                mainHandler.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cineyi_prefs", Context.MODE_PRIVATE)
        previewEnabled = prefs.getBoolean("start_with_preview", false)
        autoReconnect = prefs.getBoolean("auto_reconnect", true)
        keepScreenAwake = prefs.getBoolean("keep_screen_awake", true)
        applyKeepScreenAwake()

        setContentView(R.layout.activity_main)

        clipLogger = ClipMetadataLogger(this)
        controllerMapper = ControllerMapper(this)
        wavRecorder = SyncedWavRecorder(this)
        ashUpdater = AshUpdater(this)
        appUpdater = AppUpdater(this)
        try { logFile.writeText("=== CineYi Session Start ===\n") } catch (_: Exception) {}

        bindViews()
        wireListeners()

        // Default initial state
        applyFrameMask(FrameMask.ZOOM_16_9)
        yiClient.autoStartViewfinder = previewEnabled
        syncAllUi()
        applyOrientationLayout(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

        yiClient.listener = this
        bindToWifiNetwork()
        acquireLowLatencyWifiLock()
        initRtspPlayer()

        glMonitorView.onLog = { msg -> logDebug(msg) }
        glMonitorView.onSurfaceReady = { _ ->
            if (yiClient.isConnected && previewEnabled) {
                mainHandler.removeCallbacks(startRtspRunnable)
                mainHandler.postDelayed(startRtspRunnable, 200)
            }
        }

        mainHandler.postDelayed({ yiClient.connect() }, 300)
    }

    private fun bindViews() {
        videoStage = findViewById(R.id.videoStage)
        portraitVideoSlot = findViewById(R.id.portraitVideoSlot)
        landscapeVideoSlot = findViewById(R.id.landscapeVideoSlot)
        glMonitorView = findViewById(R.id.glMonitorView)
        cropOverlay = findViewById(R.id.cropOverlay)

        portraitRoot = findViewById(R.id.portraitRoot)
        landscapeRoot = findViewById(R.id.landscapeRoot)
        settingsOverlay = findViewById(R.id.settingsOverlay)

        // Portrait
        pBtnLogo = findViewById(R.id.pBtnLogo)
        pBtnWifi = findViewById(R.id.pBtnWifi)
        pBtnConn = findViewById(R.id.pBtnConn)
        pBatteryText = findViewById(R.id.pBatteryText)
        pBtnSettings = findViewById(R.id.pBtnSettings)
        pRemoteHeroCard = findViewById(R.id.pRemoteHeroCard)
        pTimecodeText = findViewById(R.id.pTimecodeText)
        pStateBadge = findViewById(R.id.pStateBadge)
        pResChip = findViewById(R.id.pResChip)
        pProfileChip = findViewById(R.id.pProfileChip)
        pQualityChip = findViewById(R.id.pQualityChip)
        pClipsChip = findViewById(R.id.pClipsChip)
        pPreviewBox = findViewById(R.id.pPreviewBox)
        pPreviewTimecode = findViewById(R.id.pPreviewTimecode)
        pPreviewBadge = findViewById(R.id.pPreviewBadge)
        pPreviewSpecs = findViewById(R.id.pPreviewSpecs)
        pBtnExpandLandscape = findViewById(R.id.pBtnExpandLandscape)
        pPreviewResChip = findViewById(R.id.pPreviewResChip)
        pPreviewClipsChip = findViewById(R.id.pPreviewClipsChip)
        pBtnFeed = findViewById(R.id.pBtnFeed)
        pBtnLut = findViewById(R.id.pBtnLut)
        pBtnMask = findViewById(R.id.pBtnMask)
        pBtnDesqueeze = findViewById(R.id.pBtnDesqueeze)
        pBtnFc = findViewById(R.id.pBtnFc)
        pBtnWav = findViewById(R.id.pBtnWav)
        pBtnMic = findViewById(R.id.pBtnMic)
        pBtnFocusZoom = findViewById(R.id.pBtnFocusZoom)
        pCardShutter = findViewById(R.id.pCardShutter)
        pCardIso = findViewById(R.id.pCardIso)
        pCardWb = findViewById(R.id.pCardWb)
        pCardEv = findViewById(R.id.pCardEv)
        pValShutter = findViewById(R.id.pValShutter)
        pValIso = findViewById(R.id.pValIso)
        pValWb = findViewById(R.id.pValWb)
        pValEv = findViewById(R.id.pValEv)
        pBtnRecord = findViewById(R.id.pBtnRecord)
        pRecCaption = findViewById(R.id.pRecCaption)
        pStatusFooter = findViewById(R.id.pStatusFooter)

        // Landscape
        statusText = findViewById(R.id.statusText)
        batteryText = findViewById(R.id.batteryText)
        recTimerBanner = findViewById(R.id.recTimerBanner)
        clipCountText = findViewById(R.id.clipCountText)
        streamSpecsText = findViewById(R.id.streamSpecsText)
        remoteDashboard = findViewById(R.id.remoteDashboard)
        remoteTimecodeText = findViewById(R.id.remoteTimecodeText)
        remoteStateBadge = findViewById(R.id.remoteStateBadge)
        remoteResChip = findViewById(R.id.remoteResChip)
        remoteClipsChip = findViewById(R.id.remoteClipsChip)
        btnLogo = findViewById(R.id.btnLogo)
        btnResolution = findViewById(R.id.btnResolution)
        btnColorProfile = findViewById(R.id.btnColorProfile)
        btnCrop = findViewById(R.id.btnCrop)
        btnDesqueeze = findViewById(R.id.btnDesqueeze)
        btnLook = findViewById(R.id.btnLook)
        btnFalseColor = findViewById(R.id.btnFalseColor)
        btnFocusZoom = findViewById(R.id.btnFocusZoom)
        btnPreview = findViewById(R.id.btnPreview)
        btnWifi = findViewById(R.id.btnWifi)
        btnReconnect = findViewById(R.id.btnReconnect)
        btnLandscapeSettings = findViewById(R.id.btnLandscapeSettings)
        btnExitLandscape = findViewById(R.id.btnExitLandscape)
        btnRecord = findViewById(R.id.btnRecord)
        btnShutter = findViewById(R.id.btnShutter)
        btnIso = findViewById(R.id.btnIso)
        btnWb = findViewById(R.id.btnWb)
        btnEv = findViewById(R.id.btnEv)

        // Settings
        btnSettingsBack = findViewById(R.id.btnSettingsBack)
        rowSettingsWifi = findViewById(R.id.rowSettingsWifi)
        settingsConnBadge = findViewById(R.id.settingsConnBadge)
        switchAutoReconnect = findViewById(R.id.switchAutoReconnect)
        switchStartPreview = findViewById(R.id.switchStartPreview)
        rowSettingsResolution = findViewById(R.id.rowSettingsResolution)
        valSettingsResolution = findViewById(R.id.valSettingsResolution)
        rowSettingsFramerate = findViewById(R.id.rowSettingsFramerate)
        valSettingsFramerate = findViewById(R.id.valSettingsFramerate)
        rowSettingsColorProfile = findViewById(R.id.rowSettingsColorProfile)
        valSettingsColorProfile = findViewById(R.id.valSettingsColorProfile)
        rowSettingsMic = findViewById(R.id.rowSettingsMic)
        valSettingsMic = findViewById(R.id.valSettingsMic)
        rowSettingsCodec = findViewById(R.id.rowSettingsCodec)
        valSettingsCodec = findViewById(R.id.valSettingsCodec)
        valSettingsBitrateRecap = findViewById(R.id.valSettingsBitrateRecap)
        rowSettingsTeleConverter = findViewById(R.id.rowSettingsTeleConverter)
        valSettingsTeleConverter = findViewById(R.id.valSettingsTeleConverter)
        switchLiveFeed = findViewById(R.id.switchLiveFeed)
        rowSettingsGuides = findViewById(R.id.rowSettingsGuides)
        valSettingsGuides = findViewById(R.id.valSettingsGuides)
        switchFalseColor = findViewById(R.id.switchFalseColor)
        switchKeepAwake = findViewById(R.id.switchKeepAwake)
        switchWavRec = findViewById(R.id.switchWavRec)
        rowSettingsWavSetup = findViewById(R.id.rowSettingsWavSetup)
        valSettingsWavSetup = findViewById(R.id.valSettingsWavSetup)
        rowSettingsController = findViewById(R.id.rowSettingsController)
        rowSettingsModManager = findViewById(R.id.rowSettingsModManager)
        rowSettingsDebugLog = findViewById(R.id.rowSettingsDebugLog)
        rowSettingsCameraLog = findViewById(R.id.rowSettingsCameraLog)
        rowSettingsGallery = findViewById(R.id.rowSettingsGallery)
        valSettingsStorage = findViewById(R.id.valSettingsStorage)
        progressSettingsStorage = findViewById(R.id.progressSettingsStorage)
        valSettingsFirmware = findViewById(R.id.valSettingsFirmware)
        rowSettingsAppUpdate = findViewById(R.id.rowSettingsAppUpdate)
        valSettingsAppVersion = findViewById(R.id.valSettingsAppVersion)

        // Gallery
        galleryOverlay = findViewById(R.id.galleryOverlay)
        btnGalleryBack = findViewById(R.id.btnGalleryBack)
        btnGalleryRefresh = findViewById(R.id.btnGalleryRefresh)
        galleryPlayerBox = findViewById(R.id.galleryPlayerBox)
        galleryVideoView = findViewById(R.id.galleryVideoView)
        galleryThumbImage = findViewById(R.id.galleryThumbImage)
        btnGalleryPlayOverlay = findViewById(R.id.btnGalleryPlayOverlay)
        galleryPlayerStatus = findViewById(R.id.galleryPlayerStatus)
        galleryNowPlayingText = findViewById(R.id.galleryNowPlayingText)
        btnGalleryDownloadCurrent = findViewById(R.id.btnGalleryDownloadCurrent)
        btnGalleryClosePlayer = findViewById(R.id.btnGalleryClosePlayer)
        galleryStatusText = findViewById(R.id.galleryStatusText)
        galleryListContainer = findViewById(R.id.galleryListContainer)
        val mc = MediaController(this)
        mc.setAnchorView(galleryVideoView)
        galleryVideoView.setMediaController(mc)
    }

    private fun wireListeners() {
        val openModManager = View.OnClickListener {
            if (isRecording) {
                Toast.makeText(this, "Stop recording before opening Mod Manager", Toast.LENGTH_SHORT).show()
            } else {
                showModManagerDialog()
            }
        }
        pBtnLogo.setOnClickListener(openModManager)
        btnLogo.setOnClickListener(openModManager)
        rowSettingsModManager.setOnClickListener(openModManager)

        val openSettings = View.OnClickListener {
            if (yiClient.isConnected) yiClient.requestStorageSpace()
            syncSettingsUi()
            settingsOverlay.visibility = View.VISIBLE
        }
        pBtnSettings.setOnClickListener(openSettings)
        btnLandscapeSettings.setOnClickListener(openSettings)
        btnSettingsBack.setOnClickListener { settingsOverlay.visibility = View.GONE }

        val wifiClick = View.OnClickListener { connectToYiWifi() }
        pBtnWifi.setOnClickListener(wifiClick)
        btnWifi.setOnClickListener(wifiClick)
        rowSettingsWifi.setOnClickListener {
            if (yiClient.isConnected) {
                stopRtspPlayer()
                yiClient.connect()
            } else {
                connectToYiWifi()
            }
        }

        val reconnectClick = View.OnClickListener {
            stopRtspPlayer()
            yiClient.connect()
        }
        pBtnConn.setOnClickListener(reconnectClick)
        btnReconnect.setOnClickListener(reconnectClick)

        val resClick = View.OnClickListener {
            if (isRecording) Toast.makeText(this, "Stop recording to change resolution", Toast.LENGTH_SHORT).show()
            else showResolutionPicker()
        }
        pResChip.setOnClickListener(resClick)
        pPreviewResChip.setOnClickListener(resClick)
        btnResolution.setOnClickListener(resClick)
        remoteResChip.setOnClickListener(resClick)
        rowSettingsResolution.setOnClickListener {
            if (isRecording) Toast.makeText(this, "Stop recording to change resolution", Toast.LENGTH_SHORT).show()
            else showResolutionOnlyPicker()
        }
        rowSettingsFramerate.setOnClickListener {
            if (isRecording) Toast.makeText(this, "Stop recording to change framerate", Toast.LENGTH_SHORT).show()
            else showFrameratePicker()
        }

        val profileClick = View.OnClickListener { toggleColorProfile() }
        pProfileChip.setOnClickListener(profileClick)
        btnColorProfile.setOnClickListener(profileClick)
        rowSettingsColorProfile.setOnClickListener(profileClick)

        val qualityClick = View.OnClickListener {
            if (isRecording) Toast.makeText(this, "Stop recording to change codec tier", Toast.LENGTH_SHORT).show()
            else cycleVideoQuality()
        }
        pQualityChip.setOnClickListener(qualityClick)
        rowSettingsCodec.setOnClickListener(qualityClick)
        rowSettingsTeleConverter.setOnClickListener {
            if (isRecording) {
                Toast.makeText(this, "Stop recording to change Tele-Converter", Toast.LENGTH_SHORT).show()
            } else if (maxTeleStepForPreset(currentPreset) == 0) {
                Toast.makeText(this, "Tele-Converter not available in 4K / Full Sensor", Toast.LENGTH_SHORT).show()
            } else {
                cycleTeleConverter()
            }
        }

        val micClick = View.OnClickListener { cycleMicLevel() }
        pBtnMic.setOnClickListener(micClick)
        rowSettingsMic.setOnClickListener(micClick)

        val feedClick = View.OnClickListener { setPreviewEnabled(!previewEnabled) }
        pBtnFeed.setOnClickListener(feedClick)
        btnPreview.setOnClickListener(feedClick)

        val lutClick = View.OnClickListener {
            glMonitorView.monitorLook = glMonitorView.monitorLook.next()
            syncAllUi()
        }
        pBtnLut.setOnClickListener(lutClick)
        btnLook.setOnClickListener(lutClick)

        val maskClick = View.OnClickListener { applyFrameMask(cropOverlay.frameMask.next()) }
        val maskLong = View.OnLongClickListener { showMaskPicker(); true }
        pBtnMask.setOnClickListener(maskClick)
        pBtnMask.setOnLongClickListener(maskLong)
        btnCrop.setOnClickListener(maskClick)
        btnCrop.setOnLongClickListener(maskLong)
        rowSettingsGuides.setOnClickListener { showMaskPicker() }

        val desqClick = View.OnClickListener {
            desqueeze133 = !desqueeze133
            glMonitorView.desqueeze133 = desqueeze133
            cropOverlay.desqueeze133 = desqueeze133
            syncAllUi()
            if (!isRecording && yiClient.isConnected) {
                yiClient.setSetting("video_rotate", "off")
            }
        }
        pBtnDesqueeze.setOnClickListener(desqClick)
        btnDesqueeze.setOnClickListener(desqClick)

        val fcClick = View.OnClickListener { setFalseColorEnabled(!falseColorEnabled) }
        pBtnFc.setOnClickListener(fcClick)
        btnFalseColor.setOnClickListener(fcClick)

        val focusZoomClick = View.OnClickListener { toggleFocusZoom() }
        pBtnFocusZoom.setOnClickListener(focusZoomClick)
        btnFocusZoom.setOnClickListener(focusZoomClick)

        pBtnWav.setOnClickListener { toggleWavRec() }
        pBtnWav.setOnLongClickListener { showWavSettingsMenu(); true }
        rowSettingsWavSetup.setOnClickListener { showWavSettingsMenu() }

        pBtnExpandLandscape.setOnClickListener {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        btnExitLandscape.setOnClickListener {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            mainHandler.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER }, 800)
        }

        // Exposure: Shutter & ISO remain UNLOCKED while recording!
        val shutterClick = View.OnClickListener { showShutterPicker() }
        pCardShutter.setOnClickListener(shutterClick)
        btnShutter.setOnClickListener(shutterClick)

        val isoClick = View.OnClickListener { cycleIso() }
        pCardIso.setOnClickListener(isoClick)
        btnIso.setOnClickListener(isoClick)

        val wbClick = View.OnClickListener { if (!isRecording) cycleWb() }
        pCardWb.setOnClickListener(wbClick)
        btnWb.setOnClickListener(wbClick)

        val evClick = View.OnClickListener { if (!isRecording) cycleEv() }
        pCardEv.setOnClickListener(evClick)
        btnEv.setOnClickListener(evClick)

        val recClick = View.OnClickListener {
            logDebug("UI: tap ${if (isRecording) "STOP" else "REC"} (connected=${yiClient.isConnected})")
            if (isRecording) yiClient.stopRecording() else yiClient.startRecording()
        }
        pBtnRecord.setOnClickListener(recClick)
        btnRecord.setOnClickListener(recClick)

        val logClick = View.OnClickListener { showLogDialog() }
        val galleryClick = View.OnClickListener { openGallery() }
        pClipsChip.setOnClickListener(galleryClick)
        pPreviewClipsChip.setOnClickListener(galleryClick)
        clipCountText.setOnClickListener(galleryClick)
        remoteClipsChip.setOnClickListener(galleryClick)
        rowSettingsGallery.setOnClickListener {
            settingsOverlay.visibility = View.GONE
            openGallery()
        }
        statusText.setOnClickListener(logClick)
        pStatusFooter.setOnClickListener(logClick)
        rowSettingsDebugLog.setOnClickListener(logClick)
        rowSettingsCameraLog.setOnClickListener { fetchAndShowCameraLog() }
        rowSettingsAppUpdate.setOnClickListener { checkAppUpdate() }

        btnGalleryBack.setOnClickListener { closeGallery() }
        btnGalleryRefresh.setOnClickListener { refreshGallery() }
        btnGalleryClosePlayer.setOnClickListener { stopGalleryPlayer() }
        btnGalleryPlayOverlay.setOnClickListener {
            currentGalleryItem?.let { streamGalleryVideo(it) }
        }
        btnGalleryDownloadCurrent.setOnClickListener {
            currentGalleryItem?.let { downloadGalleryItem(it) }
        }

        rowSettingsController.setOnClickListener {
            if (isRecording) {
                Toast.makeText(this, "Stop recording before remapping controller", Toast.LENGTH_SHORT).show()
            } else {
                showControllerMenu()
            }
        }

        // Settings Switches
        switchAutoReconnect.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            autoReconnect = checked
            prefs.edit().putBoolean("auto_reconnect", checked).apply()
        }
        switchStartPreview.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            prefs.edit().putBoolean("start_with_preview", checked).apply()
            yiClient.autoStartViewfinder = checked
        }
        switchLiveFeed.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            setPreviewEnabled(checked)
        }
        switchFalseColor.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            setFalseColorEnabled(checked)
        }
        switchKeepAwake.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            keepScreenAwake = checked
            prefs.edit().putBoolean("keep_screen_awake", checked).apply()
            applyKeepScreenAwake()
        }
        switchWavRec.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            if (checked != wavRecEnabled) toggleWavRec()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    private fun applyOrientationLayout(isLandscape: Boolean) {
        val targetSlot = if (isLandscape) landscapeVideoSlot else portraitVideoSlot
        if (videoStage.parent !== targetSlot) {
            (videoStage.parent as? ViewGroup)?.removeView(videoStage)
            targetSlot.addView(
                videoStage,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
        }
        if (isLandscape) {
            portraitRoot.visibility = View.GONE
            landscapeRoot.visibility = View.VISIBLE
            hideSystemUI()
        } else {
            landscapeRoot.visibility = View.GONE
            portraitRoot.visibility = View.VISIBLE
            showSystemUI()
        }
        syncPreviewVisibility()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (galleryOverlay.visibility == View.VISIBLE) {
            closeGallery()
            return
        }
        if (settingsOverlay.visibility == View.VISIBLE) {
            settingsOverlay.visibility = View.GONE
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun openGallery() {
        if (isRecording) {
            Toast.makeText(this, "Stop recording before opening Gallery", Toast.LENGTH_SHORT).show()
            return
        }
        stopRtspPlayer()
        galleryOverlay.visibility = View.VISIBLE
        refreshGallery()
    }

    private fun closeGallery() {
        stopGalleryPlayer()
        galleryOverlay.visibility = View.GONE
        if (previewEnabled && yiClient.isConnected) {
            mainHandler.removeCallbacks(startRtspRunnable)
            mainHandler.postDelayed(startRtspRunnable, 300)
        }
    }

    private fun stopGalleryPlayer() {
        try { galleryVideoView.stopPlayback() } catch (_: Exception) {}
        galleryPlayerBox.visibility = View.GONE
        galleryThumbImage.setImageBitmap(null)
        galleryThumbImage.visibility = View.GONE
        btnGalleryPlayOverlay.visibility = View.GONE
        galleryPlayerStatus.visibility = View.GONE
        currentGalleryItem = null
    }

    private fun refreshGallery() {
        galleryStatusText.text = "Loading http://192.168.42.1/DCIM/ ..."
        galleryListContainer.removeAllViews()
        galleryClient.listMedia { items, err ->
            runOnUiThread {
                if (err != null) {
                    galleryStatusText.text = err
                    return@runOnUiThread
                }
                galleryStatusText.text = "${items.size} items on microSD (tap to stream)"
                renderGalleryItems(items)
            }
        }
    }

    private fun renderGalleryItems(items: List<YiMediaItem>) {
        galleryListContainer.removeAllViews()
        val dp = resources.displayMetrics.density
        for (item in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card_dark)
                setPadding((14 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.bottomMargin = (8 * dp).toInt()
                layoutParams = lp
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val title = TextView(this).apply {
                text = item.name
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = android.graphics.Typeface.MONOSPACE
            }
            val sub = TextView(this).apply {
                val tag = when {
                    !item.isVideo -> "PHOTO"
                    item.proxyUrl != null -> "VIDEO • FAST PROXY"
                    else -> "VIDEO • FULL STREAM"
                }
                val sz = if (item.sizeText.isNotEmpty()) " • ${item.sizeText}" else ""
                text = "${item.folder} • $tag$sz"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 10f
                typeface = android.graphics.Typeface.MONOSPACE
            }
            infoCol.addView(title)
            infoCol.addView(sub)
            row.addView(infoCol)

            if (item.isVideo) {
                val btnPlay = TextView(this).apply {
                    text = "PLAY"
                    setTextColor(Color.parseColor("#6EE7B7"))
                    textSize = 11f
                    typeface = android.graphics.Typeface.MONOSPACE
                    setBackgroundResource(R.drawable.bg_card_btn)
                    setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
                    setOnClickListener { streamGalleryVideo(item) }
                }
                row.addView(btnPlay)
            }

            val btnSave = TextView(this).apply {
                text = "SAVE"
                setTextColor(Color.parseColor("#93C5FD"))
                textSize = 11f
                typeface = android.graphics.Typeface.MONOSPACE
                setBackgroundResource(R.drawable.bg_card_btn)
                setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginStart = (6 * dp).toInt()
                layoutParams = lp
                setOnClickListener { downloadGalleryItem(item) }
            }
            row.addView(btnSave)

            if (item.isVideo) {
                row.setOnClickListener { showGalleryThumbnail(item) }
            }
            galleryListContainer.addView(row)
        }
    }

    private fun showGalleryThumbnail(item: YiMediaItem) {
        currentGalleryItem = item
        val streamUrl = item.proxyUrl ?: item.url
        val modeLabel = if (item.proxyUrl != null) "PROXY" else "FULL"
        galleryNowPlayingText.text = "${item.name} ($modeLabel)"
        galleryPlayerBox.visibility = View.VISIBLE
        try { galleryVideoView.stopPlayback() } catch (_: Exception) {}
        galleryVideoView.visibility = View.INVISIBLE
        galleryThumbImage.setImageBitmap(null)
        galleryThumbImage.visibility = View.VISIBLE
        btnGalleryPlayOverlay.visibility = View.VISIBLE
        galleryPlayerStatus.text = "Loading thumbnail..."
        galleryPlayerStatus.visibility = View.VISIBLE

        val localUrl = galleryClient.getLocalStreamUrl(streamUrl)
        Thread {
            var bmp: android.graphics.Bitmap? = null
            // 1. Fast path: if Yi saved a .THM JPEG thumbnail, decode it directly (<20ms!)
            if (item.thumbUrl != null) {
                try {
                    val conn = (java.net.URL(item.thumbUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 6000
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            bmp = conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (_: Exception) {}
            }
            // 2. Fallback: extract first keyframe from video stream
            if (bmp == null) {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(localUrl, HashMap<String, String>())
                    bmp = mmr.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } catch (_: Exception) {
                } finally {
                    try { mmr.release() } catch (_: Exception) {}
                }
            }
            runOnUiThread {
                if (currentGalleryItem?.url == item.url) {
                    galleryPlayerStatus.visibility = View.GONE
                    if (bmp != null) {
                        galleryThumbImage.setImageBitmap(bmp)
                    } else {
                        galleryPlayerStatus.text = "Tap ▶ PLAY to stream"
                        galleryPlayerStatus.visibility = View.VISIBLE
                    }
                }
            }
        }.start()
    }

    private fun streamGalleryVideo(item: YiMediaItem) {
        currentGalleryItem = item
        val streamUrl = item.proxyUrl ?: item.url
        val modeLabel = if (item.proxyUrl != null) "PROXY" else "FULL"
        galleryNowPlayingText.text = "${item.name} ($modeLabel)"
        galleryPlayerBox.visibility = View.VISIBLE
        galleryThumbImage.visibility = View.GONE
        btnGalleryPlayOverlay.visibility = View.GONE
        galleryVideoView.visibility = View.VISIBLE
        galleryPlayerStatus.text = "Buffering ${item.name}..."
        galleryPlayerStatus.visibility = View.VISIBLE
        logDebug("GALLERY: streaming $streamUrl")

        try {
            galleryVideoView.stopPlayback()
            galleryVideoView.setOnPreparedListener { mp ->
                galleryPlayerStatus.visibility = View.GONE
                mp.isLooping = false
                galleryVideoView.start()
            }
            galleryVideoView.setOnErrorListener { _, what, extra ->
                galleryPlayerStatus.text = "Stream err ($what/$extra) — try SAVE"
                galleryPlayerStatus.visibility = View.VISIBLE
                logDebug("GALLERY err: $what/$extra")
                true
            }
            galleryVideoView.setVideoURI(Uri.parse(galleryClient.getLocalStreamUrl(streamUrl)))
        } catch (e: Exception) {
            galleryPlayerStatus.text = "Play err: ${e.message}"
            galleryPlayerStatus.visibility = View.VISIBLE
        }
    }

    private fun downloadGalleryItem(item: YiMediaItem) {
        galleryStatusText.text = "Downloading ${item.name}..."
        Toast.makeText(this, "Downloading ${item.name}...", Toast.LENGTH_SHORT).show()
        galleryClient.downloadToPhone(
            context = this,
            item = item,
            onProgress = { pct ->
                runOnUiThread { galleryStatusText.text = "Downloading ${item.name}: $pct%" }
            },
            onDone = { ok, msg ->
                runOnUiThread {
                    galleryStatusText.text = msg
                    logDebug("GALLERY: $msg")
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    private fun applyKeepScreenAwake() {
        if (keepScreenAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun syncAllUi() {
        // Preset & codec
        pResChip.text = currentPreset.label
        pPreviewResChip.text = currentPreset.label
        btnResolution.text = currentPreset.label
        remoteResChip.text = currentPreset.label
        val clips = clipLogger.countExisting()
        pClipsChip.text = "CLIPS: $clips"
        pPreviewClipsChip.text = "CLIPS: $clips"
        clipCountText.text = "CLIPS\n$clips"
        remoteClipsChip.text = "CLIPS: $clips"

        // Color profile (ALog / HLG 2020)
        val profShort = if (isHlgProfile) "HLG 2020" else "ALog"
        val profColor = if (isHlgProfile) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A")
        pProfileChip.text = profShort
        pProfileChip.setTextColor(profColor)
        btnColorProfile.text = profShort
        btnColorProfile.setTextColor(profColor)

        // Video Quality / Codec Tier (ALL-I / GOP / Lite)
        val qLabel = qualityTierLabel(currentQuality)
        pQualityChip.text = qLabel

        // Mic
        val micShort = when (currentMicLevel.lowercase()) {
            "high" -> "HI"
            "low" -> "LO"
            else -> "OFF"
        }
        pBtnMic.text = "MIC: $micShort"
        pBtnMic.setTextColor(if (currentMicLevel == "mute") Color.parseColor("#FCA5A5") else Color.parseColor("#E5E7EB"))

        // LUT
        val look = glMonitorView.monitorLook
        val is709 = (look == MonitorLook.REC709)
        btnLook.text = look.label
        btnLook.setBackgroundResource(if (is709) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnLook.setTextColor(if (is709) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
        pBtnLut.text = if (is709) "LUT: 709" else "LUT: LOG"
        pBtnLut.setBackgroundResource(if (is709) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)

        // Desqueeze
        btnDesqueeze.setBackgroundResource(if (desqueeze133) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnDesqueeze.setTextColor(if (desqueeze133) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
        pBtnDesqueeze.text = if (desqueeze133) "1.33X: ON" else "1.33X: OFF"
        pBtnDesqueeze.setBackgroundResource(if (desqueeze133) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)

        // False Color
        btnFalseColor.text = if (falseColorEnabled) "FC ON" else "FC OFF"
        btnFalseColor.setBackgroundResource(if (falseColorEnabled) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnFalseColor.setTextColor(if (falseColorEnabled) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))
        pBtnFc.text = if (falseColorEnabled) "FC: ON" else "FC: OFF"
        pBtnFc.setBackgroundResource(if (falseColorEnabled) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)
        pBtnFc.setTextColor(if (falseColorEnabled) Color.parseColor("#6EE7B7") else Color.parseColor("#9CA3AF"))

        // 1:1 Focus Zoom
        pBtnFocusZoom.text = if (focusZoomEnabled) "1:1 ON" else "1:1"
        pBtnFocusZoom.setBackgroundResource(if (focusZoomEnabled) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)
        pBtnFocusZoom.setTextColor(if (focusZoomEnabled) Color.parseColor("#6EE7B7") else Color.parseColor("#9CA3AF"))
        btnFocusZoom.text = if (focusZoomEnabled) "1:1 ON" else "1:1"
        btnFocusZoom.setBackgroundResource(if (focusZoomEnabled) R.drawable.bg_pill_btn_active else R.drawable.bg_pill_btn)
        btnFocusZoom.setTextColor(if (focusZoomEnabled) Color.parseColor("#FDE68A") else Color.parseColor("#D1D5DB"))

        // WAV
        pBtnWav.text = if (wavRecEnabled) "WAV: ON" else "WAV: OFF"
        pBtnWav.setBackgroundResource(if (wavRecEnabled) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)
        pBtnWav.setTextColor(if (wavRecEnabled) Color.parseColor("#6EE7B7") else Color.parseColor("#9CA3AF"))

        // Exposure readouts
        val shutterDisp = if (currentShutterAngle == ShutterAngle.AUTO) {
            if (currentShutterYi == "auto") "AUTO" else currentShutterYi
        } else {
            "${currentShutterAngle.actualAngleLabel(currentPreset.fps, yiClient.isPalStandard)} ($currentShutterYi)"
        }
        pValShutter.text = shutterDisp
        btnShutter.text = if (currentShutterYi == "auto") "SHUTTER\nAUTO" else "${currentShutterAngle.actualAngleLabel(currentPreset.fps, yiClient.isPalStandard)}\n$currentShutterYi"
        pValIso.text = currentIso.uppercase()
        btnIso.text = "ISO\n${currentIso.uppercase()}"
        pValWb.text = currentWb.uppercase()
        btnWb.text = "WB\n${currentWb.uppercase()}"
        pValEv.text = currentEv
        btnEv.text = "EV\n$currentEv"

        syncPreviewVisibility()
        syncSettingsUi()
    }

    private fun syncPreviewVisibility() {
        pBtnFeed.text = if (previewEnabled) "FEED: ON" else "FEED: OFF"
        pBtnFeed.setBackgroundResource(if (previewEnabled) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)
        pBtnFeed.setTextColor(if (previewEnabled) Color.parseColor("#6EE7B7") else Color.parseColor("#FFFFFF"))

        btnPreview.text = if (previewEnabled) "FEED\nON" else "FEED\nOFF"
        btnPreview.setTextColor(if (previewEnabled) Color.parseColor("#6EE7B7") else Color.parseColor("#FCA5A5"))

        if (previewEnabled) {
            pRemoteHeroCard.visibility = View.GONE
            pPreviewBox.visibility = View.VISIBLE
            glMonitorView.visibility = View.VISIBLE
            cropOverlay.showReticle = true
            remoteDashboard.visibility = View.GONE
        } else {
            pPreviewBox.visibility = View.GONE
            pRemoteHeroCard.visibility = View.VISIBLE
            glMonitorView.visibility = View.INVISIBLE
            cropOverlay.showReticle = false
            remoteDashboard.visibility = View.VISIBLE
            streamSpecsText.text = "REMOTE MODE • PREVIEW OFF"
            pPreviewSpecs.text = "REMOTE MODE • PREVIEW OFF"
        }
    }

    private fun syncSettingsUi() {
        suppressSwitchCallbacks = true
        settingsConnBadge.text = if (yiClient.isConnected) "● CONN" else "● OFFLINE"
        settingsConnBadge.setTextColor(if (yiClient.isConnected) Color.parseColor("#6EE7B7") else Color.parseColor("#FCA5A5"))
        switchAutoReconnect.isChecked = autoReconnect
        switchStartPreview.isChecked = prefs.getBoolean("start_with_preview", false)
        valSettingsResolution.text = resolutionGroupName(currentPreset)
        valSettingsFramerate.text = "${currentPreset.fps}fps"
        valSettingsColorProfile.text = if (isHlgProfile) "HLG 2020 (Rec.2020)" else "ALog (Apple Log)"
        valSettingsColorProfile.setTextColor(if (isHlgProfile) Color.parseColor("#6EE7B7") else Color.parseColor("#FDE68A"))
        valSettingsMic.text = currentMicLevel.uppercase()
        valSettingsCodec.text = "${qualityTierLabel(currentQuality)} • H.265 10-Bit"
        valSettingsBitrateRecap.text = bitrateRecapText(currentPreset, currentQuality)
        val maxTele = maxTeleStepForPreset(currentPreset)
        if (teleConverterStep > maxTele) teleConverterStep = 0
        valSettingsTeleConverter.text = when {
            maxTele == 0 -> "N/A (4K Full)"
            teleConverterStep == 1 -> "1.5× MEDIUM"
            teleConverterStep == 2 -> "2.0× NARROW"
            else -> "WIDE (1.0×)"
        }
        valSettingsTeleConverter.setTextColor(
            if (teleConverterStep == 0 || maxTele == 0) Color.parseColor("#9CA3AF") else Color.parseColor("#FDE68A")
        )
        switchLiveFeed.isChecked = previewEnabled
        valSettingsGuides.text = cropOverlay.frameMask.label.replace("\n", " ")
        switchFalseColor.isChecked = falseColorEnabled
        switchKeepAwake.isChecked = keepScreenAwake
        switchWavRec.isChecked = wavRecEnabled
        valSettingsWavSetup.text = "${wavRecorder.sampleRate / 1000}kHz ${if (wavRecorder.isStereo) "Stereo" else "Mono"}"
        valSettingsFirmware.text = when {
            !yiClient.isConnected -> "Not connected"
            yiClient.swVersion.isEmpty() -> "Reading..."
            yiClient.isSupportedFirmware -> "${yiClient.swVersion.take(14)} ✓"
            else -> "⚠ ${yiClient.swVersion.take(14)}"
        }
        val (_, verName) = appUpdater.currentVersion()
        valSettingsAppVersion.text = "v$verName • Check ›"
        suppressSwitchCallbacks = false
    }

    private fun setPreviewEnabled(enabled: Boolean) {
        if (previewEnabled == enabled) return
        previewEnabled = enabled
        yiClient.autoStartViewfinder = enabled
        syncAllUi()
        if (enabled) {
            if (yiClient.isConnected) {
                yiClient.startViewfinder()
                mainHandler.removeCallbacks(startRtspRunnable)
                mainHandler.postDelayed(startRtspRunnable, 600)
            }
        } else {
            stopRtspPlayer()
            if (yiClient.isConnected && !isRecording) {
                yiClient.stopViewfinder()
            }
        }
    }

    private fun toggleFocusZoom() {
        if (isRecording) {
            Toast.makeText(this, "1:1 Focus Zoom disabled while recording", Toast.LENGTH_SHORT).show()
            return
        }
        focusZoomEnabled = !focusZoomEnabled
        syncAllUi()
        yiClient.setSetting("video_sharpness", if (focusZoomEnabled) "high" else "low")
    }

    private fun setFalseColorEnabled(enabled: Boolean) {
        falseColorEnabled = enabled
        glMonitorView.falseColorEnabled = enabled
        cropOverlay.showFalseColorLegend = enabled
        syncAllUi()
    }

    private fun qualityTierLabel(q: String): String = when (q.lowercase()) {
        "s.fine" -> "ALL-I"
        "fine" -> "GOP"
        else -> "Lite"
    }

    private fun bitrateRecapText(preset: VideoPreset, quality: String): String {
        val isLite = !quality.equals("S.Fine", ignoreCase = true) && !quality.equals("Fine", ignoreCase = true)
        val gopStr = when (quality.lowercase()) {
            "s.fine" -> "All-I (N=1)"
            "fine" -> "Short-GOP (N=8)"
            else -> "Lite Long-GOP (N=24)"
        }
        val yi = preset.yiValue
        val mbps = when {
            yi.startsWith("4000x3008") -> if (isLite) 100 else 190
            yi.startsWith("3840x2160") && preset.fps >= 48 -> if (isLite) 100 else 190
            yi.startsWith("3840x2160") -> if (isLite) 90 else 190
            yi.startsWith("2720x1520") && preset.fps >= 48 -> if (isLite) 90 else 175
            yi.startsWith("2720x") -> if (isLite) 75 else 175
            yi.startsWith("1920x1440") && preset.fps == 24 -> if (isLite) 50 else 175
            yi.startsWith("1920x1440") && preset.fps >= 48 -> if (isLite) 75 else 100
            yi.startsWith("1920x1440") -> if (isLite) 50 else 100
            yi.startsWith("1920x1080") && preset.fps >= 120 -> if (isLite) 100 else 190
            yi.startsWith("1920x1080") && preset.fps == 60 -> if (isLite) 50 else 100
            yi.startsWith("1920x1080") && preset.fps == 24 -> if (isLite) 50 else 175
            yi.startsWith("1920x1080") -> if (isLite) 50 else 75
            yi.startsWith("1280x720") -> if (isLite) 90 else 190
            else -> if (isLite) 75 else 175
        }
        return "$mbps Mbps • $gopStr"
    }

    private fun maxTeleStepForPreset(preset: VideoPreset): Int = when {
        preset.yiValue.startsWith("4000x") || preset.yiValue.startsWith("3840x") -> 0 // 4K / Full: no lossless crop
        preset.yiValue.startsWith("2720x") -> 1 // 2.7K: Medium (1.5x) only
        else -> 2 // 1440p / 1080p / 720p: Medium (1.5x) + Narrow (2.0x)
    }

    private fun cycleTeleConverter() {
        val maxStep = maxTeleStepForPreset(currentPreset)
        if (maxStep == 0) return
        val next = if (teleConverterStep >= maxStep) 0 else teleConverterStep + 1
        teleConverterStep = next
        focusZoomEnabled = false
        syncAllUi()
        val fov = when (next) {
            1 -> "medium"
            2 -> "narrow"
            else -> "wide"
        }
        yiClient.setSetting("fov", fov)
    }

    private fun cycleVideoQuality() {
        val idx = YI_QUALITY_OPTIONS.indexOfFirst { it.equals(currentQuality, ignoreCase = true) }.coerceAtLeast(0)
        currentQuality = YI_QUALITY_OPTIONS[(idx + 1) % YI_QUALITY_OPTIONS.size]
        syncAllUi()
        yiClient.setSetting("video_quality", currentQuality)
    }

    private fun toggleColorProfile() {
        isHlgProfile = !isHlgProfile
        syncAllUi()
        yiClient.setSetting("video_flat_color", if (isHlgProfile) "yi" else "flat")
    }

    private fun applyFrameMask(mask: FrameMask) {
        cropOverlay.frameMask = mask
        glMonitorView.zoomTargetAspect = if (mask.zoomToFill) mask.aspect else 0f
        btnCrop.text = mask.label
        val shortMask = mask.label.replace("\n", " ")
        pBtnMask.text = "MASK: $shortMask"
        pBtnMask.setBackgroundResource(if (mask != FrameMask.OFF) R.drawable.bg_card_btn_active else R.drawable.bg_card_btn)
        valSettingsGuides.text = shortMask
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

    private fun cycleMicLevel() {
        val idx = YI_MIC_OPTIONS.indexOf(currentMicLevel)
        currentMicLevel = YI_MIC_OPTIONS[(idx + 1) % YI_MIC_OPTIONS.size]
        syncAllUi()
        yiClient.setSetting("mic_level", currentMicLevel)
    }

    private fun toggleWavRec() {
        if (!wavRecEnabled) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
                syncSettingsUi()
                return
            }
            wavRecEnabled = true
        } else {
            wavRecEnabled = false
            wavRecorder.stop()
        }
        syncAllUi()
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
            .setTitle("WAV Recorder Settings")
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
                                syncSettingsUi()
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
                                syncSettingsUi()
                                showWavSettingsMenu()
                            }
                            .setNegativeButton("Back") { _, _ -> showWavSettingsMenu() }
                            .show()
                    }
                    2 -> {
                        wavRecorder.isStereo = !wavRecorder.isStereo
                        syncSettingsUi()
                        showWavSettingsMenu()
                    }
                    3 -> {
                        wavRecorder.sampleRate = if (wavRecorder.sampleRate == 48000) 44100 else 48000
                        syncSettingsUi()
                        showWavSettingsMenu()
                    }
                }
            }
            .setPositiveButton("Done", null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            wavRecEnabled = true
            syncAllUi()
            Toast.makeText(this, "Synced 48kHz WAV REC enabled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showModManagerDialog() {
        val stable = ashUpdater.getStable()
        val beta = ashUpdater.getBeta()
        if (yiClient.isConnected && yiClient.swVersion.isEmpty()) yiClient.refreshSettings()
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
                pStatusFooter.text = msg
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                if (msg.contains("Uploaded", ignoreCase = true) || msg.contains("Reboot", ignoreCase = true)) {
                    AlertDialog.Builder(this)
                        .setTitle("Update Complete")
                        .setMessage("autoexec.ash has been written to the camera.\n\nPlease manually reboot the camera (power OFF then ON), even if the screen still says \"Receiving Firmware...\".")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun checkAppUpdate() {
        Toast.makeText(this, "Checking GitHub for CineYi update...", Toast.LENGTH_SHORT).show()
        appUpdater.checkForUpdate { info, err ->
            runOnUiThread {
                if (err != null || info == null) {
                    Toast.makeText(this, err ?: "Update check failed", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                if (info.isUpdateAvailable) {
                    AlertDialog.Builder(this)
                        .setTitle("Update Available (v${info.versionName})")
                        .setMessage("Installed: v${info.currentVersionName}\nLatest: v${info.versionName}\n\nDownload & install in-place now?")
                        .setPositiveButton("Update Now") { _, _ ->
                            valSettingsAppVersion.text = "Downloading 0%..."
                            appUpdater.downloadAndInstall(
                                apkUrl = info.apkUrl,
                                onProgress = { pct ->
                                    runOnUiThread { valSettingsAppVersion.text = "Downloading $pct%..." }
                                },
                                onDone = { ok, msg ->
                                    runOnUiThread {
                                        valSettingsAppVersion.text = if (ok) "Installing..." else "v${info.currentVersionName} • Check ›"
                                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                                    }
                                }
                            )
                        }
                        .setNegativeButton("Later", null)
                        .show()
                } else {
                    Toast.makeText(this, "CineYi v${info.currentVersionName} is up to date!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun fetchAndShowCameraLog() {
        Toast.makeText(this, "Fetching RtosActive.log from Yi...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val candidates = listOf(
                    "http://192.168.42.1/RtosActive.log",
                    "http://192.168.42.1/LOG/RtosActive.log",
                    "http://192.168.42.1/MISC/RtosActive.log",
                    "http://192.168.42.1/DCIM/RtosActive.log"
                )
                var fullText: String? = null
                var foundUrl = ""
                for (u in candidates) {
                    val conn = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 3000
                        readTimeout = 8000
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            fullText = conn.inputStream.bufferedReader().use { it.readText() }
                            foundUrl = u
                            break
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                if (fullText == null) {
                    runOnUiThread {
                        Toast.makeText(this, "RtosActive.log not found on HTTP root (404)", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                val lines = fullText.lines()
                val tail = lines.takeLast(160).joinToString("\n")
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("${foundUrl.substringAfterLast('/')} (last ${minOf(160, lines.size)} / ${lines.size})")
                        .setMessage(if (tail.isBlank()) "(empty)" else tail)
                        .setPositiveButton("Copy Tail") { _, _ ->
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Yi RtosActive.log", tail))
                            Toast.makeText(this, "Copied last ${minOf(160, lines.size)} lines", Toast.LENGTH_SHORT).show()
                        }
                        .setNeutralButton("Copy Full") { _, _ ->
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Yi RtosActive.log", fullText))
                            Toast.makeText(this, "Copied full log (${lines.size} lines)", Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton("Close", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Log fetch err: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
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
                    val msg = if (isRecording) "REC • ${currentPreset.label} ($info)" else "LIVE • ${currentPreset.label} ($info)"
                    statusText.text = msg
                    pStatusFooter.text = msg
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
                val brStr = if (bitrateKbps >= 1000) String.format(Locale.US, "%.2f Mbps", bitrateKbps / 1000f) else "$bitrateKbps kbps"
                val line = String.format(Locale.US, "%s • %dx%d • %.1f fps • %s • %s", codec, width, height, fps, brStr, transport)
                runOnUiThread {
                    streamSpecsText.text = line
                    pPreviewSpecs.text = line
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    logDebug("RTSP err: $message -> retry (UDP)")
                    statusText.text = "RTSP retrying (UDP)..."
                    pStatusFooter.text = "RTSP retrying (UDP)..."
                    mainHandler.removeCallbacks(startRtspRunnable)
                    mainHandler.postDelayed(startRtspRunnable, 800)
                }
            }

            override fun onLog(message: String) {
                runOnUiThread { logDebug(message) }
            }
        }
    }

    private fun connectToYiWifi() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                yiWifiCallback?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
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
                            pStatusFooter.text = "Yi Wi-Fi joined, connecting..."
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
        rtspPlayer.start("rtsp://192.168.42.1/live", surface, preferTcp = false)
    }

    private fun stopRtspPlayer() {
        mainHandler.removeCallbacks(startRtspRunnable)
        rtspPlayer.stop()
        streamSpecsText.text = if (previewEnabled) "STREAM: --" else "REMOTE MODE • PREVIEW OFF"
    }

    private fun resolutionGroupName(preset: VideoPreset): String = when {
        preset.yiValue.startsWith("4000x3008") -> "Full (4000×3008 4:3)"
        preset.isOpenGate43 && preset.label.startsWith("2.7K") -> "2.7K 4:3 Open Gate"
        preset.isOpenGate43 -> "1440P 4:3 Open Gate"
        preset.label.startsWith("4K") -> "4K (16:9)"
        preset.label.startsWith("2.7K") -> "2.7K (16:9)"
        preset.label.startsWith("720p") -> "720p (16:9)"
        else -> "1080p (16:9)"
    }

    private fun applyChosenPreset(chosen: VideoPreset) {
        currentPreset = chosen
        if (chosen.isOpenGate43 && cropOverlay.frameMask == FrameMask.OFF) {
            applyFrameMask(FrameMask.ZOOM_16_9)
        }
        if (currentShutterAngle != ShutterAngle.AUTO) {
            currentShutterYi = currentShutterAngle.toYiShutter(chosen.fps, yiClient.isPalStandard)
        }
        syncAllUi()
        stopRtspPlayer()
        yiClient.setResolution(chosen, currentShutterAngle)
    }

    private fun showResolutionOnlyPicker() {
        val groups = CINEYI_PRESETS.map { resolutionGroupName(it) }.distinct()
        val curGroup = resolutionGroupName(currentPreset)
        val checked = groups.indexOf(curGroup).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Resolution")
            .setSingleChoiceItems(groups.toTypedArray(), checked) { dialog, which ->
                val targetGroup = groups[which]
                val candidates = CINEYI_PRESETS.filter { resolutionGroupName(it) == targetGroup }
                val chosen = candidates.firstOrNull { it.fps == currentPreset.fps } ?: candidates.first()
                applyChosenPreset(chosen)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFrameratePicker() {
        val curGroup = resolutionGroupName(currentPreset)
        val candidates = CINEYI_PRESETS.filter { resolutionGroupName(it) == curGroup }
        val labels = candidates.map { "${it.fps}fps" }.toTypedArray()
        val checked = candidates.indexOfFirst { it.fps == currentPreset.fps }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Framerate ($curGroup)")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                applyChosenPreset(candidates[which])
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showResolutionPicker() {
        val labels = CINEYI_PRESETS.map { it.label }.toTypedArray()
        val checked = CINEYI_PRESETS.indexOfFirst { it.yiValue == currentPreset.yiValue }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Resolution & Frame Rate")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                applyChosenPreset(CINEYI_PRESETS[which])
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
                syncAllUi()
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
        syncAllUi()
        yiClient.setSetting("video_shutter", currentShutterYi)
    }

    private fun stepIso(delta: Int) {
        val idx = YI_ISO_OPTIONS.indexOf(currentIso).coerceAtLeast(0)
        val next = (idx + delta).coerceIn(0, YI_ISO_OPTIONS.lastIndex)
        if (next != idx) {
            currentIso = YI_ISO_OPTIONS[next]
            syncAllUi()
            yiClient.setSetting("iq_video_iso", currentIso)
        }
    }

    private fun stepEv(delta: Int) {
        val idx = YI_EV_OPTIONS.indexOf(currentEv).coerceAtLeast(0)
        val next = (idx + delta).coerceIn(0, YI_EV_OPTIONS.lastIndex)
        if (next != idx) {
            currentEv = YI_EV_OPTIONS[next]
            syncAllUi()
            yiClient.setSetting("iq_video_ev", currentEv)
        }
    }

    private fun cycleIso() {
        val idx = YI_ISO_OPTIONS.indexOf(currentIso)
        currentIso = YI_ISO_OPTIONS[(idx + 1) % YI_ISO_OPTIONS.size]
        syncAllUi()
        yiClient.setSetting("iq_video_iso", currentIso)
    }

    private fun cycleWb() {
        val idx = YI_WB_OPTIONS.indexOf(currentWb)
        currentWb = YI_WB_OPTIONS[(idx + 1) % YI_WB_OPTIONS.size]
        syncAllUi()
        yiClient.setSetting("iq_video_wb", currentWb)
    }

    private fun cycleEv() {
        val idx = YI_EV_OPTIONS.indexOf(currentEv)
        currentEv = YI_EV_OPTIONS[(idx + 1) % YI_EV_OPTIONS.size]
        syncAllUi()
        yiClient.setSetting("iq_video_ev", currentEv)
    }

    private fun executeAction(action: CineAction) {
        if (isRecording && !action.allowWhileRecording) return
        logDebug("PAD: ${action.label}")
        when (action) {
            CineAction.REC_TOGGLE -> btnRecord.performClick()
            CineAction.LUT_TOGGLE -> btnLook.performClick()
            CineAction.FC_TOGGLE -> setFalseColorEnabled(!falseColorEnabled)
            CineAction.MASK_NEXT -> applyFrameMask(cropOverlay.frameMask.next())
            CineAction.DESQUEEZE_TOGGLE -> btnDesqueeze.performClick()
            CineAction.FEED_TOGGLE -> setPreviewEnabled(!previewEnabled)
            CineAction.FOCUS_ZOOM -> toggleFocusZoom()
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
            .setItems(items) { _, which -> showLearnInputDialog(actions[which]) }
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

    // ==================== YiCameraClient.Listener ====================

    override fun onConnectionChanged(connected: Boolean, statusText: String) {
        runOnUiThread {
            logDebug("CONN: $statusText")
            this.statusText.text = statusText
            pStatusFooter.text = statusText
            val col = if (connected) Color.parseColor("#6EE7B7") else Color.parseColor("#FCA5A5")
            this.statusText.setTextColor(col)
            pBtnConn.setTextColor(col)
            btnReconnect.setTextColor(col)
            syncSettingsUi()
            mainHandler.removeCallbacks(autoReconnectRunnable)
            if (!connected && autoReconnect) {
                mainHandler.postDelayed(autoReconnectRunnable, 5000)
            }
        }
    }

    override fun onStreamingStopped() {
        runOnUiThread {
            logDebug("CAM: streaming_stop")
            stopRtspPlayer()
            statusText.text = "Switching stream..."
            pStatusFooter.text = "Switching stream..."
        }
    }

    override fun onRtspReady() {
        runOnUiThread {
            logDebug("CAM: rtsp_ready (rec=$isRecording)")
            if (previewEnabled) {
                mainHandler.removeCallbacks(startRtspRunnable)
                mainHandler.postDelayed(startRtspRunnable, 500)
            }
        }
    }

    override fun onRecordingChanged(recording: Boolean) {
        runOnUiThread {
            isRecording = recording
            cropOverlay.isRecording = recording
            // WB & EV locked during recording; SHUTTER & ISO stay UNLOCKED!
            val lockAlpha = if (recording) 0.40f else 1.0f
            btnWb.alpha = lockAlpha
            btnEv.alpha = lockAlpha
            pCardWb.alpha = lockAlpha
            pCardEv.alpha = lockAlpha
            mainHandler.removeCallbacks(recTimerRunnable)
            if (recording) {
                focusZoomEnabled = false
                syncAllUi()
                recSeconds = 0
                if (wavRecEnabled) wavRecorder.start { msg -> runOnUiThread { logDebug(msg) } }
                btnRecord.setBackgroundResource(R.drawable.bg_rec_active)
                btnRecord.text = ""
                pBtnRecord.setBackgroundResource(R.drawable.bg_rec_active)
                pBtnRecord.text = ""
                pRecCaption.text = "RECORDING • TAP TO STOP"
                pRecCaption.setTextColor(Color.parseColor("#EF4444"))
                recTimerBanner.text = "● REC 00:00"
                recTimerBanner.visibility = View.VISIBLE
                pTimecodeText.text = "00:00:00:00"
                pPreviewTimecode.text = "00:00:00:00"
                remoteTimecodeText.text = "00:00:00:00"
                val red = Color.parseColor("#EF4444")
                pStateBadge.text = "REC"
                pStateBadge.setTextColor(red)
                pPreviewBadge.text = "REC"
                pPreviewBadge.setTextColor(red)
                remoteStateBadge.text = "REC"
                remoteStateBadge.setTextColor(red)
                mainHandler.postDelayed(recTimerRunnable, 1000)
            } else {
                wavRecorder.stop()
                btnRecord.setBackgroundResource(R.drawable.bg_rec_idle)
                btnRecord.text = "REC"
                pBtnRecord.setBackgroundResource(R.drawable.bg_rec_idle)
                pBtnRecord.text = "REC"
                pRecCaption.text = "TAP TO RECORD"
                pRecCaption.setTextColor(Color.parseColor("#6B7280"))
                recTimerBanner.visibility = View.GONE
                pTimecodeText.text = "00:00:00:00"
                pPreviewTimecode.text = "00:00:00:00"
                remoteTimecodeText.text = "00:00:00:00"
                val gray = Color.parseColor("#9CA3AF")
                pStateBadge.text = "STBY"
                pStateBadge.setTextColor(gray)
                pPreviewBadge.text = "STBY"
                pPreviewBadge.setTextColor(gray)
                remoteStateBadge.text = "STBY"
                remoteStateBadge.setTextColor(gray)
            }
        }
    }

    override fun onResolutionUpdated(yiValue: String) {
        runOnUiThread {
            val match = CINEYI_PRESETS.find { it.yiValue == yiValue }
            if (match != null) {
                currentPreset = match
            }
            syncAllUi()
        }
    }

    override fun onColorProfileUpdated(isHlg: Boolean) {
        runOnUiThread {
            isHlgProfile = isHlg
            syncAllUi()
        }
    }

    override fun onQualityUpdated(quality: String) {
        runOnUiThread {
            currentQuality = quality
            syncAllUi()
        }
    }

    override fun onMicLevelUpdated(micLevel: String) {
        runOnUiThread {
            currentMicLevel = micLevel
            syncAllUi()
        }
    }

    override fun onFirmwareUpdated(swVersion: String, supported: Boolean) {
        runOnUiThread {
            logDebug("FW: $swVersion (supported=$supported)")
            syncSettingsUi()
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
            syncAllUi()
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
        yiClient.requestStorageSpace()
        runOnUiThread {
            syncAllUi()
            val extra = if (wavName != null) " + $wavName" else ""
            logDebug("LOGGED: ${rec.clipName} -> ${rec.suggestedName}$extra")
            Toast.makeText(this, "Saved: ${rec.clipName}$extra", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onBatteryUpdated(percent: Int) {
        runOnUiThread {
            val txt = "BAT $percent%"
            batteryText.text = txt
            pBatteryText.text = txt
            val low = percent <= 12
            val col = if (low) Color.parseColor("#EF4444") else Color.parseColor("#E5E7EB")
            batteryText.setTextColor(if (low) col else Color.parseColor("#FDE68A"))
            pBatteryText.setTextColor(col)
            if (low && !warnedLowBattery) {
                warnedLowBattery = true
                Toast.makeText(this, "⚠ Yi 4K+ battery low ($percent%) — stop & swap soon!", Toast.LENGTH_LONG).show()
            } else if (percent > 15) {
                warnedLowBattery = false
            }
        }
    }

    override fun onStorageUpdated(usedKb: Long, totalKb: Long) {
        runOnUiThread {
            val usedGb = usedKb / (1024.0 * 1024.0)
            val totalGb = totalKb / (1024.0 * 1024.0)
            val pct = if (totalKb > 0L) ((usedKb * 100L) / totalKb).toInt().coerceIn(0, 100) else 0
            valSettingsStorage.text = String.format(Locale.US, "%.1f / %.0f GB", usedGb, totalGb)
            progressSettingsStorage.progress = pct
        }
    }

    override fun onLog(message: String) {
        runOnUiThread {
            logDebug(message)
            statusText.text = message
            pStatusFooter.text = message
        }
    }

    private fun hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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

    private fun showSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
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
        mainHandler.removeCallbacks(autoReconnectRunnable)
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
        galleryClient.stopProxy()
        wavRecorder.stop()
        rtspPlayer.stop()
        glMonitorView.releaseSurface()
    }
}
