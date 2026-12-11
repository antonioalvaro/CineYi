package com.cineyi.monitor

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ClipMetaRecord(
    val clipName: String,
    val suggestedName: String,
    val timestampMs: Long,
    val isoTime: String,
    val resolution: String,
    val colorProfile: String,
    val fps: Int,
    val shutterAngle: String,
    val shutterYi: String,
    val iso: String,
    val wb: String,
    val ev: String,
    val durationSec: Int,
    val sizeBytes: Long
)

/**
 * Logs each recorded clip's exact camera filename + accurate phone date/time + exposure metadata
 * to Android/data/com.cineyi.monitor/files/cineyi_clips.jsonl for desktop renaming & timestamping.
 */
class ClipMetadataLogger(private val context: Context) {

    val logFile: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "cineyi_clips.jsonl")
    private var clipCounter = countExisting()

    fun countExisting(): Int {
        if (!logFile.exists()) return 0
        return try { logFile.readLines().count { it.isNotBlank() } } catch (_: Exception) { 0 }
    }

    fun appendClip(
        rawPath: String,
        sizeBytes: Long,
        durationSec: Int,
        preset: VideoPreset,
        colorProfile: String,
        shutterAngle: String,
        shutterYi: String,
        iso: String,
        wb: String,
        ev: String
    ): ClipMetaRecord {
        clipCounter++
        val clipName = rawPath.substringAfterLast('/').ifBlank { "YI_UNKNOWN.MP4" }
        val nowMs = System.currentTimeMillis()
        val now = Date(nowMs)
        val nameDateFmt = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val suggested = String.format(Locale.US, "YI_%s_%03d.MP4", nameDateFmt.format(now), clipCounter)
        val record = ClipMetaRecord(
            clipName = clipName,
            suggestedName = suggested,
            timestampMs = nowMs,
            isoTime = isoFmt.format(now),
            resolution = preset.label,
            colorProfile = colorProfile,
            fps = preset.fps,
            shutterAngle = shutterAngle,
            shutterYi = shutterYi,
            iso = iso,
            wb = wb,
            ev = ev,
            durationSec = durationSec,
            sizeBytes = sizeBytes
        )
        val json = JSONObject()
            .put("clip_name", record.clipName)
            .put("suggested_name", record.suggestedName)
            .put("timestamp_ms", record.timestampMs)
            .put("iso_time", record.isoTime)
            .put("resolution", record.resolution)
            .put("color_profile", record.colorProfile)
            .put("fps", record.fps)
            .put("shutter_angle", record.shutterAngle)
            .put("shutter_yi", record.shutterYi)
            .put("iso", record.iso)
            .put("wb", record.wb)
            .put("ev", record.ev)
            .put("duration_sec", record.durationSec)
            .put("size_bytes", record.sizeBytes)

        try {
            logFile.parentFile?.mkdirs()
            logFile.appendText(json.toString() + "\n")
            syncLogToDocuments()
        } catch (_: Exception) {}

        return record
    }

    /** Mirrors cineyi_clips.jsonl to Documents/CineYi/cineyi_clips.jsonl so it is directly visible in File Manager. */
    private fun syncLogToDocuments() {
        try {
            if (!logFile.exists()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val collection = MediaStore.Files.getContentUri("external")
                val relPath = "${Environment.DIRECTORY_DOCUMENTS}/CineYi/"
                val sel = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                val selArgs = arrayOf("cineyi_clips.jsonl", relPath)
                var uri = resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), sel, selArgs, null)?.use { c ->
                    if (c.moveToFirst()) {
                        android.content.ContentUris.withAppendedId(collection, c.getLong(0))
                    } else null
                }
                if (uri == null) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "cineyi_clips.jsonl")
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    }
                    uri = resolver.insert(collection, values)
                }
                if (uri != null) {
                    resolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(logFile.readBytes())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val pubDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "CineYi")
                pubDir.mkdirs()
                logFile.copyTo(File(pubDir, "cineyi_clips.jsonl"), overwrite = true)
            }
        } catch (_: Exception) {}
    }
}
