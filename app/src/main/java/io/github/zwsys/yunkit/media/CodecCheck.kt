package io.github.zwsys.yunkit.media

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel as PL
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import java.io.File

/**
 * 解码器检测：reads the video's tracks (codec, profile → bit depth / HDR, size, fps, bitrate, audio codec)
 * and checks each property against every decoder on this phone, so the user sees exactly which part
 * is not supported instead of a generic "无法播放".
 */
object CodecCheck {
    class Track(
        val mime: String, val isVideo: Boolean, val width: Int, val height: Int, val fps: Float, val bitrate: Int,
        val profile: Int, val level: Int, val transfer: Int, val rotation: Int, val channels: Int, val sampleRate: Int,
        val format: MediaFormat,
    ) {
        val codecName get() = codecLabel(mime)
        val bitDepth: Int get() = when {
            mime == MediaFormat.MIMETYPE_VIDEO_HEVC && profile in setOf(PL.HEVCProfileMain10, PL.HEVCProfileMain10HDR10, PL.HEVCProfileMain10HDR10Plus) -> 10
            mime == MediaFormat.MIMETYPE_VIDEO_VP9 && profile in setOf(PL.VP9Profile2, PL.VP9Profile3, PL.VP9Profile2HDR, PL.VP9Profile3HDR, PL.VP9Profile2HDR10Plus, PL.VP9Profile3HDR10Plus) -> 10
            Build.VERSION.SDK_INT >= 29 && mime == MediaFormat.MIMETYPE_VIDEO_AV1 && profile in setOf(PL.AV1ProfileMain10, PL.AV1ProfileMain10HDR10, PL.AV1ProfileMain10HDR10Plus) -> 10
            mime == MediaFormat.MIMETYPE_VIDEO_AVC && profile in setOf(PL.AVCProfileHigh10, PL.AVCProfileHigh422, PL.AVCProfileHigh444) -> 10
            transfer == 6 || transfer == 7 -> 10
            else -> 8
        }
        val hdr: String? get() = when {
            mime == "video/dolby-vision" -> "杜比视界"
            mime == MediaFormat.MIMETYPE_VIDEO_HEVC && profile == PL.HEVCProfileMain10HDR10Plus -> "HDR10+"
            mime == MediaFormat.MIMETYPE_VIDEO_HEVC && profile == PL.HEVCProfileMain10HDR10 -> "HDR10"
            transfer == 6 -> "HDR10（PQ）"
            transfer == 7 -> "HLG"
            else -> null
        }
    }

    class Decoder(val name: String, val hardware: Boolean, val caps: MediaCodecInfo.CodecCapabilities)

    /** One row of the verdict table. */
    class Check(val item: String, val need: String, val ok: Boolean?, val detail: String)

    class Report(val file: File, val tracks: List<Track>, val durationUs: Long, val checks: List<Check>, val verdict: String, val decoders: List<String>)

    fun codecLabel(mime: String) = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_AVC -> "H.264 / AVC"
        MediaFormat.MIMETYPE_VIDEO_HEVC -> "H.265 / HEVC"
        MediaFormat.MIMETYPE_VIDEO_VP9 -> "VP9"
        MediaFormat.MIMETYPE_VIDEO_VP8 -> "VP8"
        "video/av01" -> "AV1"
        "video/dolby-vision" -> "杜比视界"
        MediaFormat.MIMETYPE_VIDEO_MPEG4 -> "MPEG-4"
        MediaFormat.MIMETYPE_VIDEO_H263 -> "H.263"
        MediaFormat.MIMETYPE_VIDEO_MPEG2 -> "MPEG-2"
        "audio/mp4a-latm" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/flac" -> "FLAC"
        "audio/ac3" -> "杜比 AC-3"
        "audio/eac3" -> "杜比 E-AC-3"
        "audio/eac3-joc" -> "杜比全景声（E-AC-3 JOC）"
        "audio/true-hd" -> "杜比 TrueHD"
        "audio/vnd.dts", "audio/dts" -> "DTS"
        "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/raw" -> "PCM"
        else -> mime
    }

    private fun isHw(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
        else !info.name.lowercase().let { it.startsWith("omx.google.") || it.startsWith("c2.android.") || it.contains(".sw.") || it.startsWith("omx.ffmpeg") }

    fun decoders(mime: String): List<Decoder> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }
        .mapNotNull { i -> try { Decoder(i.name, isHw(i), i.getCapabilitiesForType(mime)) } catch (_: Exception) { null } }
        .sortedByDescending { it.hardware }

    /** Every decoder on the phone, for the tools page. */
    fun allDecoders(): List<Pair<String, String>> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }.flatMap { i ->
        i.supportedTypes.map { t ->
            val c = try { i.getCapabilitiesForType(t) } catch (_: Exception) { null }
            val v = c?.videoCapabilities
            val extra = if (v != null) " · 最大 ${v.supportedWidths.upper}×${v.supportedHeights.upper}" +
                (if (Build.VERSION.SDK_INT >= 29) perfText(v) else "") else ""
            "${codecLabel(t)}" to "${i.name}${if (isHw(i)) "（硬件）" else "（软件）"}$extra"
        }
    }.sortedBy { it.first }

    private fun perfText(v: MediaCodecInfo.VideoCapabilities): String {
        if (Build.VERSION.SDK_INT < 29) return ""
        val pts = v.supportedPerformancePoints ?: return ""
        val best = pts.maxByOrNull { it.toString().length } ?: return ""
        return if (pts.any { it.covers(MediaCodecInfo.VideoCapabilities.PerformancePoint.UHD_60) }) " · 4K60"
        else if (pts.any { it.covers(MediaCodecInfo.VideoCapabilities.PerformancePoint.UHD_30) }) " · 4K30"
        else if (pts.any { it.covers(MediaCodecInfo.VideoCapabilities.PerformancePoint.FHD_60) }) " · 1080p60" else ""
    }

    fun analyze(f: File): Report {
        val ex = MediaExtractor()
        val tracks = ArrayList<Track>()
        var dur = 0L
        try {
            ex.setDataSource(f.path)
            for (i in 0 until ex.trackCount) {
                val fm = ex.getTrackFormat(i)
                val mime = fm.getString(MediaFormat.KEY_MIME) ?: continue
                fun int(k: String, d: Int = 0) = try { if (fm.containsKey(k)) fm.getInteger(k) else d } catch (_: Exception) { try { fm.getFloat(k).toInt() } catch (_: Exception) { d } }
                val fps = try { if (fm.containsKey(MediaFormat.KEY_FRAME_RATE)) (try { fm.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() } catch (_: Exception) { fm.getFloat(MediaFormat.KEY_FRAME_RATE) }) else 0f } catch (_: Exception) { 0f }
                if (fm.containsKey(MediaFormat.KEY_DURATION)) dur = maxOf(dur, fm.getLong(MediaFormat.KEY_DURATION))
                tracks += Track(mime, mime.startsWith("video/"), int(MediaFormat.KEY_WIDTH), int(MediaFormat.KEY_HEIGHT), fps, int(MediaFormat.KEY_BIT_RATE),
                    int(MediaFormat.KEY_PROFILE, -1), int(MediaFormat.KEY_LEVEL, -1), int(MediaFormat.KEY_COLOR_TRANSFER, -1),
                    int("rotation-degrees"), int(MediaFormat.KEY_CHANNEL_COUNT), int(MediaFormat.KEY_SAMPLE_RATE), fm)
            }
        } finally { ex.release() }
        if (tracks.isEmpty()) throw java.io.IOException("读不出这个文件的音视频轨道（封装格式不支持或文件损坏）")

        // Overall bitrate estimate when the container does not state it.
        val totalBps = if (dur > 0) (f.length() * 8.0 / (dur / 1e6)).toLong() else 0L
        val checks = ArrayList<Check>()
        val decoderNames = ArrayList<String>()
        val problems = ArrayList<String>()
        var softOk = false

        tracks.filter { it.isVideo }.forEach { t ->
            val ds = decoders(t.mime)
            ds.forEach { decoderNames += "${it.name}（${if (it.hardware) "硬件" else "软件"}）" }
            val hw = ds.filter { it.hardware }
            checks += Check("视频编码", t.codecName, ds.isNotEmpty(),
                if (ds.isEmpty()) "本机没有任何 ${t.codecName} 解码器" else "硬件 ${hw.size} 个、软件 ${ds.size - hw.size} 个")
            if (ds.isEmpty()) { problems += "本机没有 ${t.codecName} 解码器"; return@forEach }
            val pool = hw.ifEmpty { ds }
            val poolName = if (hw.isNotEmpty()) "硬件解码器" else "（只有软件解码器）"

            if (t.profile >= 0) {
                val okP = pool.any { d -> d.caps.profileLevels.any { it.profile == t.profile } }
                val need = profileName(t.mime, t.profile) + " · ${t.bitDepth}-bit"
                checks += Check("档次 / 位深", need, okP, if (okP) "$poolName 支持" else "$poolName 不支持这个档次" + if (t.bitDepth == 10) "（10-bit）" else "")
                if (!okP) problems += "$poolName 不支持 ${profileName(t.mime, t.profile)}" + if (t.bitDepth == 10) "（10-bit）" else ""
                if (t.level > 0 && okP) {
                    val maxLv = pool.flatMap { d -> d.caps.profileLevels.filter { it.profile == t.profile }.map { it.level } }.maxOrNull() ?: 0
                    val okL = maxLv >= t.level
                    checks += Check("级别（Level）", levelName(t.mime, t.level), okL, if (okL) "最高支持 ${levelName(t.mime, maxLv)}" else "最高只到 ${levelName(t.mime, maxLv)}，可能解不动")
                    if (!okL) problems += "级别超出（需要 ${levelName(t.mime, t.level)}，最高 ${levelName(t.mime, maxLv)}）"
                }
            }

            t.hdr?.let { h ->
                val disp = hdrDisplay()
                checks += Check("HDR", h, null, "屏幕：${disp}；不支持 HDR 的屏幕会按 SDR 显示，颜色可能偏灰")
            }

            if (t.width > 0 && t.height > 0) {
                val okSize = pool.any { it.caps.videoCapabilities?.isSizeSupported(t.width, t.height) == true }
                val okRot = pool.any { it.caps.videoCapabilities?.isSizeSupported(t.height, t.width) == true }
                val maxW = pool.mapNotNull { it.caps.videoCapabilities?.supportedWidths?.upper }.maxOrNull() ?: 0
                val maxH = pool.mapNotNull { it.caps.videoCapabilities?.supportedHeights?.upper }.maxOrNull() ?: 0
                checks += Check("分辨率", "${t.width}×${t.height}" + (if (t.rotation != 0) "（旋转 ${t.rotation}°）" else ""), okSize || okRot,
                    when { okSize -> "支持（最大 ${maxW}×${maxH}）"; okRot -> "横过来支持；竖拍视频一般也能解"; else -> "超出，最大 ${maxW}×${maxH}" })
                if (!okSize && !okRot) problems += "分辨率 ${t.width}×${t.height} 超出（最大 ${maxW}×${maxH}）"

                val fps = if (t.fps > 0) t.fps.toDouble() else 30.0
                if (okSize || okRot) {
                    val (w, h) = if (okSize) t.width to t.height else t.height to t.width
                    val okRate = pool.any { it.caps.videoCapabilities?.areSizeAndRateSupported(w, h, fps) == true }
                    var perf: Boolean? = null
                    if (Build.VERSION.SDK_INT >= 29) {
                        val pts = pool.flatMap { it.caps.videoCapabilities?.supportedPerformancePoints.orEmpty() }
                        if (pts.isNotEmpty()) perf = pts.any { it.covers(MediaCodecInfo.VideoCapabilities.PerformancePoint(w, h, fps.toInt().coerceAtLeast(1))) }
                    }
                    val ok = perf ?: okRate
                    checks += Check("帧率", if (t.fps > 0) "%.0f fps".format(t.fps) else "未标注（按 30）", ok,
                        if (ok) "这个分辨率下能跑到" else "这个分辨率下跑不到这么高的帧率（会卡顿或失败）" + if (perf != null) "（厂商性能表）" else "")
                    if (!ok) problems += "${t.width}×${t.height} 下解不到 %.0f fps".format(fps)
                }
            }

            val br = if (t.bitrate > 0) t.bitrate.toLong() else totalBps
            if (br > 0) {
                val maxBr = pool.mapNotNull { it.caps.videoCapabilities?.bitrateRange?.upper }.maxOrNull() ?: 0
                val ok = maxBr <= 0 || br <= maxBr
                checks += Check("码率", "%.1f Mbps".format(br / 1e6) + if (t.bitrate <= 0) "（按文件估算）" else "", ok,
                    if (maxBr > 0) "解码器上限 %.0f Mbps".format(maxBr / 1e6) else "解码器未声明上限")
                if (!ok) problems += "码率 %.0f Mbps 超过上限 %.0f Mbps".format(br / 1e6, maxBr / 1e6)
            }

            // What the phone's own software decoders (c2.android.* / OMX.google.*) could do instead.
            val sw = ds.filter { !it.hardware }
            if (hw.isNotEmpty() && sw.isNotEmpty() && t.width > 0) {
                val swSize = sw.any { d -> d.caps.videoCapabilities?.let { v -> v.isSizeSupported(t.width, t.height) || v.isSizeSupported(t.height, t.width) } == true }
                val swProf = t.profile < 0 || sw.any { d -> d.caps.profileLevels.any { it.profile == t.profile } }
                val swMax = sw.mapNotNull { it.caps.videoCapabilities?.let { v -> "${v.supportedWidths.upper}×${v.supportedHeights.upper}" } }.firstOrNull() ?: "?"
                checks += Check("系统软件解码器", "最大 $swMax", swSize && swProf,
                    if (swSize && swProf) "能解这个视频，但靠 CPU：在播放器「解码」里选「软件优先」试试，4K 可能掉帧、发热"
                    else "也不支持（需要更强的 FFmpeg 软解）")
                softOk = softOk || (swSize && swProf)
            }

            // The framework's own all-in-one verdict on the exact format.
            val fmt = MediaFormat(t.format).apply { if (containsKey(MediaFormat.KEY_FRAME_RATE) && Build.VERSION.SDK_INT == 21) setString(MediaFormat.KEY_FRAME_RATE, null) }
            val okAll = pool.any { d -> try { d.caps.isFormatSupported(fmt) } catch (_: Exception) { false } }
            checks += Check("系统综合判断", t.codecName, okAll, if (okAll) "$poolName 声明能完整解这个格式" else "$poolName 声明不能完整解（可用「强制硬解」试试）")
        }

        tracks.filter { it.mime.startsWith("audio/") }.forEach { t ->
            val ds = decoders(t.mime)
            checks += Check("音频编码", t.codecName + (if (t.channels > 0) " · ${t.channels} 声道" else "") + (if (t.sampleRate > 0) " · ${t.sampleRate / 1000.0} kHz" else ""),
                ds.isNotEmpty(), if (ds.isEmpty()) "本机没有这种音频解码器 —— 会有画面没声音" else ds.first().name)
            if (ds.isEmpty()) problems += "音频 ${t.codecName} 不支持（有画面没声音）"
        }
        if (tracks.none { it.isVideo }) checks.add(0, Check("视频", "没有视频轨道", null, "这是纯音频文件"))

        val verdict = if (problems.isEmpty()) "各项都在本机解码器的能力范围内。如果还是放不了，多半是解码器驱动的问题，可以试试「强制硬解」或换一个解码器。"
            else "硬件解码器不支持的地方：\n• " + problems.joinToString("\n• ") +
                if (softOk) "\n\n→ 系统自带的软件解码器能解，播放器「解码」里选「软件优先」试试。" else ""
        return Report(f, tracks, dur, checks, verdict, decoderNames)
    }

    private fun hdrDisplay(): String = try {
        val a = io.github.zwsys.yunkit.MainActivity.activity()
        @Suppress("DEPRECATION")
        val d = a?.windowManager?.defaultDisplay
        val types = d?.hdrCapabilities?.supportedHdrTypes?.toList().orEmpty()
        if (types.isEmpty()) "不支持 HDR" else "支持 " + types.joinToString("、") { when (it) { 1 -> "杜比视界"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "类型$it" } }
    } catch (_: Exception) { "未知" }

    fun profileName(mime: String, p: Int): String = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_HEVC -> when (p) { PL.HEVCProfileMain -> "Main"; PL.HEVCProfileMain10 -> "Main 10"; PL.HEVCProfileMainStill -> "Main Still"
            PL.HEVCProfileMain10HDR10 -> "Main 10 HDR10"; PL.HEVCProfileMain10HDR10Plus -> "Main 10 HDR10+"; else -> "档次 $p" }
        MediaFormat.MIMETYPE_VIDEO_AVC -> when (p) { PL.AVCProfileBaseline -> "Baseline"; PL.AVCProfileMain -> "Main"; PL.AVCProfileHigh -> "High"
            PL.AVCProfileHigh10 -> "High 10"; PL.AVCProfileHigh422 -> "High 4:2:2"; PL.AVCProfileHigh444 -> "High 4:4:4"; PL.AVCProfileConstrainedBaseline -> "Constrained Baseline"; PL.AVCProfileConstrainedHigh -> "Constrained High"; else -> "档次 $p" }
        MediaFormat.MIMETYPE_VIDEO_VP9 -> when (p) { PL.VP9Profile0 -> "Profile 0"; PL.VP9Profile1 -> "Profile 1"; PL.VP9Profile2, PL.VP9Profile2HDR -> "Profile 2（10-bit）"; PL.VP9Profile3, PL.VP9Profile3HDR -> "Profile 3"; else -> "档次 $p" }
        "video/av01" -> if (Build.VERSION.SDK_INT >= 29) when (p) { PL.AV1ProfileMain8 -> "Main 8-bit"; PL.AV1ProfileMain10 -> "Main 10-bit"; PL.AV1ProfileMain10HDR10 -> "Main 10 HDR10"; PL.AV1ProfileMain10HDR10Plus -> "Main 10 HDR10+"; else -> "档次 $p" } else "档次 $p"
        else -> "档次 $p"
    }

    fun levelName(mime: String, l: Int): String = when (mime) {
        MediaFormat.MIMETYPE_VIDEO_HEVC -> mapOf(PL.HEVCMainTierLevel1 to "1", PL.HEVCMainTierLevel2 to "2", PL.HEVCMainTierLevel21 to "2.1", PL.HEVCMainTierLevel3 to "3",
            PL.HEVCMainTierLevel31 to "3.1", PL.HEVCMainTierLevel4 to "4", PL.HEVCMainTierLevel41 to "4.1", PL.HEVCMainTierLevel5 to "5", PL.HEVCMainTierLevel51 to "5.1",
            PL.HEVCMainTierLevel52 to "5.2", PL.HEVCMainTierLevel6 to "6", PL.HEVCMainTierLevel61 to "6.1", PL.HEVCMainTierLevel62 to "6.2",
            PL.HEVCHighTierLevel4 to "High 4", PL.HEVCHighTierLevel41 to "High 4.1", PL.HEVCHighTierLevel5 to "High 5", PL.HEVCHighTierLevel51 to "High 5.1",
            PL.HEVCHighTierLevel52 to "High 5.2", PL.HEVCHighTierLevel6 to "High 6", PL.HEVCHighTierLevel61 to "High 6.1", PL.HEVCHighTierLevel62 to "High 6.2")[l]?.let { "Level $it" } ?: "Level #$l"
        MediaFormat.MIMETYPE_VIDEO_AVC -> mapOf(PL.AVCLevel3 to "3", PL.AVCLevel31 to "3.1", PL.AVCLevel32 to "3.2", PL.AVCLevel4 to "4", PL.AVCLevel41 to "4.1",
            PL.AVCLevel42 to "4.2", PL.AVCLevel5 to "5", PL.AVCLevel51 to "5.1", PL.AVCLevel52 to "5.2")[l]?.let { "Level $it" } ?: "Level #$l"
        else -> "Level #$l"
    }
}
