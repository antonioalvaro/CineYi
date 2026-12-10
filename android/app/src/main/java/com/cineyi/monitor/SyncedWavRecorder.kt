package com.cineyi.monitor

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Synced 48 kHz 16-bit Stereo PCM WAV recorder for USB-C digital mics / 3.5mm mics
 * connected to the Android monitor phone. Starts & stops in sync with camera REC/STOP
 * and renames the WAV to match the exact logged clip name (e.g. YI_YYYYMMDD_HHMM_001.wav).
 */
class SyncedWavRecorder(context: Context) {

    private val wavDir: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "wav").apply {
        mkdirs()
    }

    private val recording = AtomicBoolean(false)
    @Volatile private var thread: Thread? = null
    @Volatile private var currentFile: File? = null
    @Volatile private var lastCompletedFile: File? = null

    val isRecording: Boolean get() = recording.get()

    @SuppressLint("MissingPermission")
    fun start(onLog: (String) -> Unit) {
        stop()
        val sampleRate = 48000
        val channelConfig = AudioFormat.CHANNEL_IN_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
        val bufSize = (minBuf * 2).coerceAtLeast(16384)

        val sources = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.MIC
        )
        var rec: AudioRecord? = null
        var usedSrc = -1
        for (src in sources) {
            try {
                val r = AudioRecord(src, sampleRate, channelConfig, encoding, bufSize)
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

        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(wavDir, "REC_$ts.wav")
        currentFile = outFile
        lastCompletedFile = null
        recording.set(true)

        val t = Thread({
            var totalPcmBytes = 0L
            try {
                RandomAccessFile(outFile, "rw").use { raf ->
                    writeWavHeader(raf, sampleRate, 2, 16, 0L)
                    val buf = ByteArray(bufSize)
                    audioRecord.startRecording()
                    onLog("WAV REC started (48kHz stereo, src=$usedSrc)")
                    while (recording.get()) {
                        val n = audioRecord.read(buf, 0, buf.size)
                        if (n > 0) {
                            raf.write(buf, 0, n)
                            totalPcmBytes += n
                        }
                    }
                    // Finalize WAV header with exact byte counts
                    raf.seek(0)
                    writeWavHeader(raf, sampleRate, 2, 16, totalPcmBytes)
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

    /** Renames the most recently completed WAV to match the clip's suggested filename (e.g. YI_20261210_2230_001.wav). */
    fun renameLastToClip(suggestedMp4Name: String): String? {
        val src = lastCompletedFile ?: currentFile ?: return null
        if (!src.exists()) return null
        val base = suggestedMp4Name.substringBeforeLast('.')
        val dst = File(wavDir, "$base.wav")
        return if (src.renameTo(dst)) {
            lastCompletedFile = dst
            dst.name
        } else {
            src.name
        }
    }

    private fun writeWavHeader(raf: RandomAccessFile, sampleRate: Int, channels: Int, bitsPerSample: Int, dataLen: Long) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val chunkSize = 36L + dataLen
        val hdr = ByteArray(44)
        // RIFF
        hdr[0] = 'R'.code.toByte(); hdr[1] = 'I'.code.toByte(); hdr[2] = 'F'.code.toByte(); hdr[3] = 'F'.code.toByte()
        putLe32(hdr, 4, chunkSize.toInt())
        // WAVE
        hdr[8] = 'W'.code.toByte(); hdr[9] = 'A'.code.toByte(); hdr[10] = 'V'.code.toByte(); hdr[11] = 'E'.code.toByte()
        // fmt
        hdr[12] = 'f'.code.toByte(); hdr[13] = 'm'.code.toByte(); hdr[14] = 't'.code.toByte(); hdr[15] = ' '.code.toByte()
        putLe32(hdr, 16, 16)
        putLe16(hdr, 20, 1) // PCM
        putLe16(hdr, 22, channels)
        putLe32(hdr, 24, sampleRate)
        putLe32(hdr, 28, byteRate)
        putLe16(hdr, 32, blockAlign)
        putLe16(hdr, 34, bitsPerSample)
        // data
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
