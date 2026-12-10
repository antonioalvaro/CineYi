package com.cineyi.monitor

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.util.Base64
import android.view.Surface
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-low-latency direct RTSP -> Hardware MediaCodec -> Surface player.
 *
 * Designed specifically for Xiaoyi (Yi) 4K+ AmbaRTSPServer:
 *  - Ignores Yi's malformed HEVC SDP sprop-sps ([10, 0] dimensions) and feeds
 *    real in-band Annex-B VPS/SPS/PPS + IDR frames straight to Qualcomm hardware MediaCodec.
 *  - Supports both 10-bit HEVC (standby VF) and 8-bit H.264 All-I (recording VF).
 *  - Zero-copy GPU output directly into GlVideoMonitorView's SurfaceTexture.
 *  - Uses UDP RTP first for minimal latency, with automatic TCP interleaved fallback.
 */
class RtspMediaCodecPlayer {

    interface Listener {
        fun onPlaying(info: String)
        fun onVideoSizeChanged(width: Int, height: Int)
        fun onStreamStats(codec: String, width: Int, height: Int, fps: Float, bitrateKbps: Int, transport: String)
        fun onError(message: String)
        fun onLog(message: String)
    }

    var listener: Listener? = null

    private val running = AtomicBoolean(false)
    @Volatile private var workerThread: Thread? = null
    @Volatile private var rtspSocket: Socket? = null
    @Volatile private var rtpUdpSocket: DatagramSocket? = null

    fun start(url: String, surface: Surface, preferTcp: Boolean = false) {
        stop()
        running.set(true)
        val t = Thread({
            runPlayer(url, surface, preferTcp)
        }, "CineYi-RTSP")
        workerThread = t
        t.start()
    }

    fun stop() {
        running.set(false)
        try { rtspSocket?.close() } catch (_: Exception) {}
        try { rtpUdpSocket?.close() } catch (_: Exception) {}
        rtspSocket = null
        rtpUdpSocket = null
        val t = workerThread
        workerThread = null
        if (t != null && t != Thread.currentThread()) {
            try { t.join(400) } catch (_: Exception) {}
        }
    }

    private fun runPlayer(url: String, surface: Surface, preferTcp: Boolean) {
        var codec: MediaCodec? = null
        var sessionId: String? = null
        var cseq = 1

        try {
            val uri = URI(url)
            val host = uri.host ?: "192.168.42.1"
            val port = if (uri.port > 0) uri.port else 554

            val sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), 3500)
            sock.soTimeout = 3500
            rtspSocket = sock

            val input = BufferedInputStream(sock.getInputStream(), 65536)
            val output = sock.getOutputStream()

            // 1. OPTIONS
            sendRtsp(output, "OPTIONS $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nUser-Agent: CineYi/1.0\r\n\r\n")
            readRtspResponse(input)

            // 2. DESCRIBE
            sendRtsp(output, "DESCRIBE $url RTSP/1.0\r\nCSeq: ${cseq++}\r\nAccept: application/sdp\r\nUser-Agent: CineYi/1.0\r\n\r\n")
            val descResp = readRtspResponse(input)
            if (descResp.statusCode != 200) {
                throw RuntimeException("DESCRIBE failed: ${descResp.statusCode}")
            }

            val track = parseVideoTrack(url, descResp.body)
                ?: throw RuntimeException("No video track in SDP")

            val mime = if (track.isHevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
            listener?.onLog("RTSP track: ${if (track.isHevc) "HEVC" else "H264"} pt=${track.payloadType} (${if (preferTcp) "TCP" else "UDP"})")

            // 3. SETUP
            var useTcp = preferTcp
            var udpSock: DatagramSocket? = null
            var serverRtpPort = 0

            if (!useTcp) {
                udpSock = DatagramSocket(0)
                udpSock.receiveBufferSize = 512 * 1024
                udpSock.soTimeout = 1500
                rtpUdpSocket = udpSock
                val clientPort = udpSock.localPort
                sendRtsp(
                    output,
                    "SETUP ${track.controlUrl} RTSP/1.0\r\nCSeq: ${cseq++}\r\n" +
                        "Transport: RTP/AVP;unicast;client_port=$clientPort-${clientPort + 1}\r\n" +
                        "User-Agent: CineYi/1.0\r\n\r\n"
                )
                val setupResp = readRtspResponse(input)
                if (setupResp.statusCode == 200) {
                    sessionId = parseSession(setupResp.headers)
                    serverRtpPort = parseServerPort(setupResp.headers)
                } else {
                    udpSock.close()
                    rtpUdpSocket = null
                    udpSock = null
                    useTcp = true
                }
            }

            if (useTcp) {
                sendRtsp(
                    output,
                    "SETUP ${track.controlUrl} RTSP/1.0\r\nCSeq: ${cseq++}\r\n" +
                        "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n" +
                        "User-Agent: CineYi/1.0\r\n\r\n"
                )
                val setupResp = readRtspResponse(input)
                if (setupResp.statusCode != 200) {
                    throw RuntimeException("SETUP failed: ${setupResp.statusCode}")
                }
                sessionId = parseSession(setupResp.headers)
            }

            // 4. Configure Hardware MediaCodec directly onto GlVideoMonitorView Surface!
            // Ignore Yi's broken [10,0] HEVC SDP dims; use standard 640x480 initial dims.
            val format = MediaFormat.createVideoFormat(mime, 640, 480)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            format.setInteger(MediaFormat.KEY_PRIORITY, 0) // real-time priority
            format.setInteger(MediaFormat.KEY_OPERATING_RATE, 120)
            format.setInteger("vendor.qti-ext-dec-low-latency.enable", 1)

            codec = MediaCodec.createDecoderByType(mime)
            listener?.onLog("Decoder: ${codec.name} ($mime)")
            codec.configure(format, surface, null, 0)
            codec.start()

            val activeCodec = codec
            val bufInfo = MediaCodec.BufferInfo()
            var firstFrameSent = false
            var gotKeyFrame = false
            var sentConfig = false
            var lastVideoW = 640
            var lastVideoH = 480
            var nalLogCount = 0
            var statStartMs = System.currentTimeMillis()
            var statBytes = 0L
            var statFrames = 0
            val codecTag = if (track.isHevc) "HEVC HW" else "H264 HW"
            val transportTag = if (useTcp) "TCP" else "UDP"

            // Access Unit accumulator: Ambarella H2 splits 10-bit HEVC frames into 2+ slices
            // sharing the same RTP timestamp. Qualcomm c2.qti.hevc.decoder requires ALL slices
            // of a frame concatenated in ONE queueInputBuffer() call!
            val auBuf = ByteArrayOutputStream(131072)
            var auTs = -1L
            var auHasSlice = false
            var auIsKey = false

            // Cache in-band parameter sets (SPS/PPS for H264, VPS/SPS/PPS for HEVC)
            var cachedVps: ByteArray? = track.sdpVps
            var cachedSps: ByteArray? = track.sdpSps
            var cachedPps: ByteArray? = track.sdpPps

            // For H.264, seed SPS/PPS from SDP if present (H.264 SDP on Yi is valid!)
            if (!track.isHevc && track.sdpParamSets.isNotEmpty()) {
                for (nal in track.sdpParamSets) {
                    val t = nal[0].toInt() and 0x1F
                    if (t == 7) cachedSps = nal
                    if (t == 8) cachedPps = nal
                }
            }
            if (track.isHevc) {
                listener?.onLog("HEVC SDP params: vps=${cachedVps?.size ?: 0} sps=${cachedSps?.size ?: 0} pps=${cachedPps?.size ?: 0}")
            }

            fun drainOutput() {
                while (running.get()) {
                    val outIdx = activeCodec.dequeueOutputBuffer(bufInfo, 0)
                    if (outIdx >= 0) {
                        activeCodec.releaseOutputBuffer(outIdx, true)
                        statFrames++
                        if (!firstFrameSent) {
                            firstFrameSent = true
                            listener?.onPlaying(codecTag)
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val fmt = activeCodec.outputFormat
                        val w = fmt.getInteger(MediaFormat.KEY_WIDTH)
                        val h = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        if (w > 0 && h > 0 && (w != lastVideoW || h != lastVideoH)) {
                            lastVideoW = w
                            lastVideoH = h
                            listener?.onVideoSizeChanged(w, h)
                        }
                    } else {
                        break
                    }
                }
            }

            fun feedRawBuffer(bytes: ByteArray, ptsUs: Long, flags: Int) {
                if (bytes.isEmpty() || !running.get()) return
                val inIdx = activeCodec.dequeueInputBuffer(15_000)
                if (inIdx >= 0) {
                    val ib = activeCodec.getInputBuffer(inIdx) ?: return
                    ib.clear()
                    if (bytes.size <= ib.capacity()) {
                        ib.put(bytes)
                        activeCodec.queueInputBuffer(inIdx, 0, bytes.size, ptsUs, flags)
                    } else {
                        activeCodec.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                    }
                }
                drainOutput()
            }

            fun feedCombinedConfig(nals: List<ByteArray>, ptsUs: Long) {
                if (nals.isEmpty() || !running.get()) return
                val cfgOut = ByteArrayOutputStream(256)
                for (n in nals) {
                    cfgOut.write(START_CODE)
                    cfgOut.write(n)
                }
                feedRawBuffer(cfgOut.toByteArray(), ptsUs, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
            }

            fun flushAccessUnit() {
                if (!auHasSlice || auBuf.size() == 0) {
                    auBuf.reset()
                    auHasSlice = false
                    auIsKey = false
                    return
                }
                val ptsUs = (auTs and 0xFFFFFFFFL) * 1000L / 90L
                if (auIsKey) {
                    val cfg = if (track.isHevc) {
                        listOfNotNull(cachedVps, cachedSps, cachedPps)
                    } else {
                        listOfNotNull(cachedSps, cachedPps)
                    }
                    if (cfg.isNotEmpty() && !sentConfig) {
                        feedCombinedConfig(cfg, ptsUs)
                        sentConfig = true
                    }
                    gotKeyFrame = true
                }
                if (gotKeyFrame) {
                    val frameBytes = auBuf.toByteArray()
                    val flags = if (auIsKey) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    feedRawBuffer(frameBytes, ptsUs, flags)
                }
                auBuf.reset()
                auHasSlice = false
                auIsKey = false
            }

            fun onNalu(nal: ByteArray, rtpTimestamp: Long, marker: Boolean) {
                if (nal.isEmpty()) return

                // If RTP timestamp changed, previous frame is complete -> flush it first
                if (auTs != -1L && rtpTimestamp != auTs && auHasSlice) {
                    flushAccessUnit()
                }
                auTs = rtpTimestamp

                if (track.isHevc) {
                    val nalType = (nal[0].toInt() ushr 1) and 0x3F
                    if (nalLogCount < 8) {
                        nalLogCount++
                        listener?.onLog("HEVC NAL #$nalLogCount: type=$nalType len=${nal.size} M=${if (marker) 1 else 0}")
                    }
                    when (nalType) {
                        32 -> { cachedVps = nal; sentConfig = false; return }
                        33 -> { cachedSps = nal; sentConfig = false; return }
                        34 -> { cachedPps = nal; sentConfig = false; return }
                        16, 17, 18, 19, 20, 21 -> { // BLA / IDR / CRA keyframe slice
                            auIsKey = true
                            auHasSlice = true
                            auBuf.write(START_CODE)
                            auBuf.write(nal)
                        }
                        in 0..15 -> { // Non-IDR VCL slice
                            auHasSlice = true
                            auBuf.write(START_CODE)
                            auBuf.write(nal)
                        }
                        else -> { /* AUD / SEI / etc. */ }
                    }
                } else {
                    val nalType = nal[0].toInt() and 0x1F
                    when (nalType) {
                        7 -> { cachedSps = nal; sentConfig = false; return }
                        8 -> { cachedPps = nal; sentConfig = false; return }
                        5 -> { // IDR keyframe slice
                            auIsKey = true
                            auHasSlice = true
                            auBuf.write(START_CODE)
                            auBuf.write(nal)
                        }
                        in 1..4 -> { // Non-IDR slice
                            auHasSlice = true
                            auBuf.write(START_CODE)
                            auBuf.write(nal)
                        }
                        else -> { /* AUD / SEI / etc. */ }
                    }
                }

                if (marker && auHasSlice) {
                    flushAccessUnit()
                }
            }

            // 5. PLAY
            val sessHdr = if (sessionId != null) "Session: $sessionId\r\n" else ""
            sendRtsp(output, "PLAY $url RTSP/1.0\r\nCSeq: ${cseq++}\r\n${sessHdr}Range: npt=0.000-\r\nUser-Agent: CineYi/1.0\r\n\r\n")
            val playResp = readRtspResponse(input)
            if (playResp.statusCode != 200) {
                throw RuntimeException("PLAY failed: ${playResp.statusCode}")
            }

            // Send 1 tiny UDP punch packet if server gave a port
            if (!useTcp && udpSock != null && serverRtpPort > 0) {
                try {
                    val punch = byteArrayOf(0x80.toByte(), 0x00, 0x00, 0x00)
                    udpSock.send(DatagramPacket(punch, punch.size, InetAddress.getByName(host), serverRtpPort))
                } catch (_: Exception) {}
            }

            // 6. Receive RTP packets & depacketize
            val fuBuf = ByteArrayOutputStream(65536)
            var inFu = false
            var lastKeepAlive = System.currentTimeMillis()

            fun handleRtpPacket(data: ByteArray, length: Int) {
                if (length < 12) return
                val b0 = data[0].toInt() and 0xFF
                if ((b0 ushr 6) != 2) return // RTP v2
                val marker = (data[1].toInt() and 0x80) != 0
                val pt = data[1].toInt() and 0x7F
                if (track.payloadType in 0..127 && pt != track.payloadType) return

                val csrcCount = b0 and 0x0F
                val hasExt = (b0 and 0x10) != 0
                val hasPad = (b0 and 0x20) != 0
                var offset = 12 + csrcCount * 4
                if (hasExt && offset + 4 <= length) {
                    val extWords = ((data[offset + 2].toInt() and 0xFF) shl 8) or (data[offset + 3].toInt() and 0xFF)
                    offset += 4 + extWords * 4
                }
                var end = length
                if (hasPad && end > offset) {
                    val padLen = data[end - 1].toInt() and 0xFF
                    end -= padLen
                }
                if (offset >= end) return

                statBytes += (end - offset)
                val nowMs = System.currentTimeMillis()
                val elapsedMs = nowMs - statStartMs
                if (elapsedMs >= 1000L) {
                    val fps = statFrames * 1000f / elapsedMs
                    val kbps = ((statBytes * 8L) / elapsedMs).toInt()
                    listener?.onStreamStats(codecTag, lastVideoW, lastVideoH, fps, kbps, transportTag)
                    statStartMs = nowMs
                    statBytes = 0L
                    statFrames = 0
                }

                val rtpTs = ((data[4].toLong() and 0xFF) shl 24) or
                    ((data[5].toLong() and 0xFF) shl 16) or
                    ((data[6].toLong() and 0xFF) shl 8) or
                    (data[7].toLong() and 0xFF)

                if (track.isHevc) {
                    // RFC 7798 HEVC RTP
                    if (end - offset < 2) return
                    val hdr0 = data[offset].toInt() and 0xFF
                    val hdr1 = data[offset + 1].toInt() and 0xFF
                    val nalType = (hdr0 ushr 1) and 0x3F
                    when {
                        nalType < 48 -> {
                            inFu = false
                            onNalu(data.copyOfRange(offset, end), rtpTs, marker)
                        }
                        nalType == 48 -> { // AP (Aggregation Packet)
                            inFu = false
                            var p = offset + 2
                            while (p + 2 <= end) {
                                val sz = ((data[p].toInt() and 0xFF) shl 8) or (data[p + 1].toInt() and 0xFF)
                                p += 2
                                if (sz > 0 && p + sz <= end) {
                                    val isLast = (p + sz >= end)
                                    onNalu(data.copyOfRange(p, p + sz), rtpTs, marker && isLast)
                                }
                                p += sz
                            }
                        }
                        nalType == 49 -> { // FU (Fragmentation Unit)
                            if (end - offset < 3) return
                            val fuHdr = data[offset + 2].toInt() and 0xFF
                            val isStart = (fuHdr and 0x80) != 0
                            val isEnd = (fuHdr and 0x40) != 0
                            val fuType = fuHdr and 0x3F
                            if (isStart) {
                                fuBuf.reset()
                                val recon0 = (hdr0 and 0x81) or (fuType shl 1)
                                fuBuf.write(recon0)
                                fuBuf.write(hdr1)
                                fuBuf.write(data, offset + 3, end - (offset + 3))
                                inFu = true
                            } else if (inFu) {
                                fuBuf.write(data, offset + 3, end - (offset + 3))
                            }
                            if (isEnd && inFu) {
                                inFu = false
                                onNalu(fuBuf.toByteArray(), rtpTs, marker)
                            }
                        }
                    }
                } else {
                    // RFC 6184 H.264 RTP
                    val nalHdr = data[offset].toInt() and 0xFF
                    val nalType = nalHdr and 0x1F
                    when {
                        nalType in 1..23 -> {
                            inFu = false
                            onNalu(data.copyOfRange(offset, end), rtpTs, marker)
                        }
                        nalType == 24 -> { // STAP-A
                            inFu = false
                            var p = offset + 1
                            while (p + 2 <= end) {
                                val sz = ((data[p].toInt() and 0xFF) shl 8) or (data[p + 1].toInt() and 0xFF)
                                p += 2
                                if (sz > 0 && p + sz <= end) {
                                    val isLast = (p + sz >= end)
                                    onNalu(data.copyOfRange(p, p + sz), rtpTs, marker && isLast)
                                }
                                p += sz
                            }
                        }
                        nalType == 28 -> { // FU-A
                            if (end - offset < 2) return
                            val fuHdr = data[offset + 1].toInt() and 0xFF
                            val isStart = (fuHdr and 0x80) != 0
                            val isEnd = (fuHdr and 0x40) != 0
                            if (isStart) {
                                fuBuf.reset()
                                val reconHdr = (nalHdr and 0xE0) or (fuHdr and 0x1F)
                                fuBuf.write(reconHdr)
                                fuBuf.write(data, offset + 2, end - (offset + 2))
                                inFu = true
                            } else if (inFu) {
                                fuBuf.write(data, offset + 2, end - (offset + 2))
                            }
                            if (isEnd && inFu) {
                                inFu = false
                                onNalu(fuBuf.toByteArray(), rtpTs, marker)
                            }
                        }
                    }
                }
            }

            if (!useTcp && udpSock != null) {
                val pktBuf = ByteArray(65536)
                val pkt = DatagramPacket(pktBuf, pktBuf.size)
                var timeouts = 0
                while (running.get()) {
                    try {
                        udpSock.receive(pkt)
                        timeouts = 0
                        handleRtpPacket(pktBuf, pkt.length)
                        val now = System.currentTimeMillis()
                        if (now - lastKeepAlive > 20_000) {
                            lastKeepAlive = now
                            try {
                                sendRtsp(output, "OPTIONS $url RTSP/1.0\r\nCSeq: ${cseq++}\r\n${sessHdr}User-Agent: CineYi/1.0\r\n\r\n")
                            } catch (_: Exception) {}
                        }
                    } catch (_: SocketTimeoutException) {
                        timeouts++
                        if (timeouts >= 2) {
                            if (!firstFrameSent) {
                                throw RuntimeException("UDP timeout (no RTP)")
                            } else {
                                throw RuntimeException("Stream stalled")
                            }
                        }
                    }
                }
            } else {
                // RTP over TCP interleaved ($ <ch> <len_hi> <len_lo> <payload>)
                sock.soTimeout = 4000
                val hdr4 = ByteArray(4)
                var rtpBuf = ByteArray(65536)
                while (running.get()) {
                    val b = input.read()
                    if (b < 0) break
                    if (b == '$'.code) {
                        if (!readFully(input, hdr4, 0, 3)) break
                        val channel = hdr4[0].toInt() and 0xFF
                        val len = ((hdr4[1].toInt() and 0xFF) shl 8) or (hdr4[2].toInt() and 0xFF)
                        if (len > rtpBuf.size) rtpBuf = ByteArray(len)
                        if (!readFully(input, rtpBuf, 0, len)) break
                        if (channel == 0) {
                            handleRtpPacket(rtpBuf, len)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (running.get()) {
                listener?.onError(e.message ?: "RTSP error")
            }
        } finally {
            try {
                val s = rtspSocket
                if (s != null && !s.isClosed && sessionId != null) {
                    sendRtsp(s.getOutputStream(), "TEARDOWN $url RTSP/1.0\r\nCSeq: ${cseq}\r\nSession: $sessionId\r\n\r\n")
                }
            } catch (_: Exception) {}
            try { rtspSocket?.close() } catch (_: Exception) {}
            try { rtpUdpSocket?.close() } catch (_: Exception) {}
            rtspSocket = null
            rtpUdpSocket = null
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
        }
    }

    private data class RtspResp(val statusCode: Int, val headers: Map<String, String>, val body: String)
    private data class VideoTrack(
        val controlUrl: String,
        val isHevc: Boolean,
        val payloadType: Int,
        val sdpParamSets: List<ByteArray>,
        val sdpVps: ByteArray? = null,
        val sdpSps: ByteArray? = null,
        val sdpPps: ByteArray? = null
    )

    private fun sendRtsp(out: OutputStream, req: String) {
        out.write(req.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun readRtspResponse(input: BufferedInputStream): RtspResp {
        val headerBuf = ByteArrayOutputStream()
        var prev3 = 0
        var prev2 = 0
        var prev1 = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw RuntimeException("RTSP EOF")
            headerBuf.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
            prev3 = prev2; prev2 = prev1; prev1 = b
        }
        val lines = headerBuf.toString("US-ASCII").split("\r\n")
        val statusCode = lines.firstOrNull()?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
        }
        val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (contentLen > 0) {
            val bodyBytes = ByteArray(contentLen)
            readFully(input, bodyBytes, 0, contentLen)
            String(bodyBytes, Charsets.US_ASCII)
        } else ""
        return RtspResp(statusCode, headers, body)
    }

    private fun readFully(input: BufferedInputStream, dst: ByteArray, off: Int, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = input.read(dst, off + read, len - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun parseSession(headers: Map<String, String>): String? {
        return headers["session"]?.substringBefore(';')?.trim()
    }

    private fun parseServerPort(headers: Map<String, String>): Int {
        val tr = headers["transport"] ?: return 0
        val m = Regex("server_port=(\\d+)").find(tr) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    private fun parseVideoTrack(baseUrl: String, sdp: String): VideoTrack? {
        var inVideo = false
        var isHevc = false
        var payloadType = -1
        var control = ""
        val paramSets = mutableListOf<ByteArray>()
        var sdpVps: ByteArray? = null
        var sdpSps: ByteArray? = null
        var sdpPps: ByteArray? = null

        for (rawLine in sdp.split("\r\n", "\n")) {
            val line = rawLine.trim()
            if (line.startsWith("m=")) {
                inVideo = line.startsWith("m=video")
                continue
            }
            if (!inVideo) continue

            if (line.startsWith("a=rtpmap:")) {
                val rest = line.removePrefix("a=rtpmap:")
                val parts = rest.split(" ")
                if (parts.size >= 2) {
                    val codecName = parts[1].uppercase()
                    if (codecName.startsWith("H265") || codecName.startsWith("HEVC")) {
                        isHevc = true
                        payloadType = parts[0].toIntOrNull() ?: -1
                    } else if (codecName.startsWith("H264") || codecName.startsWith("AVC")) {
                        isHevc = false
                        payloadType = parts[0].toIntOrNull() ?: -1
                    }
                }
            } else if (line.startsWith("a=control:")) {
                control = line.removePrefix("a=control:").trim()
            } else if (line.startsWith("a=fmtp:")) {
                val m = Regex("sprop-parameter-sets=([^;\\s]+)").find(line)
                if (m != null) {
                    for (b64 in m.groupValues[1].split(",")) {
                        try {
                            val decoded = Base64.decode(b64.trim(), Base64.DEFAULT)
                            if (decoded.isNotEmpty()) paramSets.add(decoded)
                        } catch (_: Exception) {}
                    }
                }
                Regex("sprop-vps=([^;\\s]+)").find(line)?.let {
                    try { sdpVps = Base64.decode(it.groupValues[1].trim(), Base64.DEFAULT) } catch (_: Exception) {}
                }
                Regex("sprop-sps=([^;\\s]+)").find(line)?.let {
                    try { sdpSps = Base64.decode(it.groupValues[1].trim(), Base64.DEFAULT) } catch (_: Exception) {}
                }
                Regex("sprop-pps=([^;\\s]+)").find(line)?.let {
                    try { sdpPps = Base64.decode(it.groupValues[1].trim(), Base64.DEFAULT) } catch (_: Exception) {}
                }
            }
        }

        if (payloadType < 0) return null
        val controlUrl = when {
            control.isEmpty() || control == "*" -> baseUrl
            control.startsWith("rtsp://") -> control
            else -> "${baseUrl.trimEnd('/')}/${control.trimStart('/')}"
        }
        return VideoTrack(controlUrl, isHevc, payloadType, paramSets, sdpVps, sdpSps, sdpPps)
    }

    companion object {
        private val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
