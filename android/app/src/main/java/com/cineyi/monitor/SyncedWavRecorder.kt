package com.cineyi.monitor

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class WavAudioProcessing(val label: String, val androidSource: Int) {
    RAW("RAW (Unprocessed)", MediaRecorder.AudioSource.UNPROCESSED),
    CAMCORDER("Camcorder", MediaRecorder.AudioSource.CAMCORDER),
    MIC("Standard Mic", MediaRecorder.AudioSource.MIC);
}

/**
 * Synced PCM WAV recorder for USB-C digital mics / 3.5mm mics / internal mic
 * connected to the Android monitor phone. Starts & stops in sync with camera REC/STOP
 * and names every WAV with BOTH the camera's Yi filename and timestamped name:
 *   e.g. YI031401__YI_20261210_2335_001.wav
 */
class SyncedWavRecorder(private val context: Context) {

    private val prefs = context.getSharedPreferences("cineyi_wav_prefs", Context.MODE_PRIVATE)
    private val wavDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "wav").apply {
        mkdirs()
    }

    private val recording = AtomicBoolean(false)
    @Volatile private var thread: Thread? = null
    @Volatile private var currentFile: File? = null
    @Volatile private var lastCompletedFile: File? = null

    val isRecording: Boolean get() = recording.get()

    var processing: WavAudioProcessing
        get() = WavAudioProcessing.entries.getOrElse(prefs.getInt("proc", 0)) { WavAudioProcessing.RAW }
        set(value) { prefs.edit().putInt("proc", value.ordinal).apply() }

    var isStereo: Boolean
        get() = prefs.getBoolean("stereo", true)
        set(value) { prefs.edit().putBoolean("stereo", value).apply() }

    var sampleRate: Int
        get() = prefs.getInt("sample_rate", 48000)
        set(value) { prefs.edit().putInt("sample_rate", value).apply() }

    /** -1 = Auto (prefers external USB-C / 3.5mm mic if connected), else AudioDeviceInfo.id */
    var preferredDeviceId: Int
        get() = prefs.getInt("device_id", -1)
        set(value) { prefs.edit().putInt("device_id", value).apply() }

    fun listInputDevices(): List<Pair<Int, String>> {
        val list = mutableListOf(-1 to "Auto (Prefer USB / 3.5mm)")
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val devs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            for (d in devs) {
                val typeName = when (d.type) {
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-C Mic"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Mic"
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
                    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone Mic"
                    else -> continue
                }
                val prod = d.productName?.toString()?.takeIf { it.isNotBlank() }
                val label = if (prod != null) "$typeName ($prod)" else "$typeName #${d.id}"
                list.add(d.id to label)
            }
        } catch (_: Exception) {}
        return list
    }

    private fun resolvePreferredDevice(): AudioDeviceInfo? {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val devs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val id = preferredDeviceId
            if (id != -1) {
                return devs.firstOrNull { it.id == id }
            }
            // Auto: prefer USB-C mic first, then 3.5mm wired mic, else default
            return devs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            } ?: devs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }
        } catch (_: Exception) {
            return null
        }
    }

    @SuppressLint("MissingPermission")
    fun start(onLog: (String) -> Unit) {
        stop()
        val sr = sampleRate
        val channels = if (isStereo) 2 else 1
        val channelConfig = if (isStereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sr, channelConfig, encoding)
        val bufSize = (minBuf * 2).coerceAtLeast(16384)

        val primarySrc = processing.androidSource
        val fallbackSources = intArrayOf(
            primarySrc,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.MIC
        ).distinct()

        var rec: AudioRecord? = null
        var usedSrc = -1
        for (src in fallbackSources) {
            try {
                val r = AudioRecord(src, sr, channelConfig, encoding, bufSize)
                if (r.state == AudioRecord.STATE_INITIALIZED) {
                    rec = r
                    usedSrc = src
                    break
                } else {
                    r.release()
                }
            } catch (_: Exception) {}
        }
        val audioRecord = rec ?: run {
            onLog("WAV err: failed to init AudioRecord")
            return
        }

        val prefDev = resolvePreferredDevice()
        if (prefDev != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            audioRecord.preferredDevice = prefDev
        }

        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(wavDir, "REC_$ts.wav")
        currentFile = outFile
        lastCompletedFile = null
        recording.set(true)

        val devLabel = prefDev?.productName?.toString() ?: "default"
        val t = Thread({
            var totalPcmBytes = 0L
            try {
                RandomAccessFile(outFile, "rw").use { raf ->
                    writeWavHeader(raf, sr, channels, 16, 0L)
                    val buf = ByteArray(bufSize)
                    audioRecord.startRecording()
                    onLog("WAV REC started (${sr / 1000}kHz ${if (channels == 2) "ST" else "MONO"}, ${processing.label}, dev=$devLabel, src=$usedSrc)")
                    while (recording.get()) {
                        val n = audioRecord.read(buf, 0, buf.size)
                        if (n > 0) {
                            raf.write(buf, 0, n)
                            totalPcmBytes += n
                        }
                    }
                    raf.seek(0)
                    writeWavHeader(raf, sr, channels, 16, totalPcmBytes)
                }
                lastCompletedFile = outFile
                onLog("WAV saved: ${outFile.name} (${totalPcmBytes / 1024} KB)")
            } catch (e: Exception) {
                onLog("WAV err: ${e.message}")
            } finally {
                try { audioRecord.stop() } catch (_: Exception) {}
                try { audioRecord.release() } catch (_: Exception) {}
            }
        }, "CineYi-WAV")
        thread = t
        t.start()
    }

    fun stop() {
        if (!recording.getAndSet(false)) return
        val t = thread
        thread = null
        if (t != null && t != Thread.currentThread()) {
            try { t.join(800) } catch (_: Exception) {}
        }
    }

    /**
     * Renames the completed WAV to include BOTH the original Yi SD filename and the
     * timestamped suggested filename (e.g. YI031401__YI_20261210_2335_001.wav)
     * and exports it directly to Documents/CineYi/wav/ via MediaStore!
     */
    fun renameLastToClip(yiClipName: String, suggestedMp4Name: String): String? {
        val src = lastCompletedFile ?: currentFile ?: return null
        if (!src.exists()) return null
        val yiBase = yiClipName.substringBeforeLast('.').ifBlank { "YI" }
        val sugBase = suggestedMp4Name.substringBeforeLast('.')
        val finalName = "${yiBase}__${sugBase}.wav"
        val dst = File(wavDir, finalName)
        val localFile = if (src.renameTo(dst)) {
            lastCompletedFile = dst
            dst
        } else {
            src
        }
        exportToDocuments(localFile, finalName)
        return localFile.name
    }

    private fun exportToDocuments(source: File, displayName: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/CineYi/wav")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { inp -> inp.copyTo(out) }
                }
            } else {
                @Suppress("DEPRECATION")
                val pubDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "CineYi/wav")
                pubDir.mkdirs()
                source.copyTo(File(pubDir, displayName), overwrite = true)
            }
        } catch (_: Exception) {}
    }

    private fun writeWavHeader(raf: RandomAccessFile, sampleRate: Int, channels: Int, bitsPerSample: Int, dataLen: Long) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val chunkSize = 36L + dataLen
        val hdr = ByteArray(44)
        hdr[0] = 'R'.code.toByte(); hdr[1] = 'I'.code.toByte(); hdr[2] = 'F'.code.toByte(); hdr[3] = 'F'.code.toByte()
        putLe32(hdr, 4, chunkSize.toInt())
        hdr[8] = 'W'.code.toByte(); hdr[9] = 'A'.code.toByte(); hdr[10] = 'V'.code.toByte(); hdr[11] = 'E'.code.toByte()
        hdr[12] = 'f'.code.toByte(); hdr[13] = 'm'.code.toByte(); hdr[14] = 't'.code.toByte(); hdr[15] = ' '.code.toByte()
        putLe32(hdr, 16, 16)
        putLe16(hdr, 20, 1) // PCM
        putLe16(hdr, 22, channels)
        putLe32(hdr, 24, sampleRate)
        putLe32(hdr, 28, byteRate)
        putLe16(hdr, 32, blockAlign)
        putLe16(hdr, 34, bitsPerSample)
        hdr[36] = 'd'.code.toByte(); hdr[37] = 'a'.code.toByte(); hdr[38] = 't'.code.toByte(); hdr[39] = 'a'.code.toByte()
        putLe32(hdr, 40, dataLen.toInt())
        raf.write(hdr)
    }

    private fun putLe16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putLe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte()
        b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
