package io.github.zwsys.yunkit.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.zwsys.yunkit.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import io.github.zwsys.yunkit.MainActivity
import io.github.zwsys.yunkit.fs.FileOps
import io.github.zwsys.yunkit.fs.FileTypes
import io.github.zwsys.yunkit.fs.Kind
import io.github.zwsys.yunkit.fs.Prefs
import io.github.zwsys.yunkit.media.PlaybackService
import io.github.zwsys.yunkit.ui.C
import io.github.zwsys.yunkit.ui.Centered
import io.github.zwsys.yunkit.ui.IconBtn
import io.github.zwsys.yunkit.ui.Ic
import io.github.zwsys.yunkit.ui.Loading
import io.github.zwsys.yunkit.ui.Nav
import io.github.zwsys.yunkit.ui.Screen
import io.github.zwsys.yunkit.ui.Ui
import io.github.zwsys.yunkit.ui.io
import kotlinx.coroutines.delay
import java.io.File

/** Siblings of [f] of the same kind, sorted like the file list (by name), for swipe / playlist. */
internal fun siblings(f: File, kind: Kind): List<File> {
    val dir = f.parentFile ?: return listOf(f)
    val list = dir.listFiles()?.filter { it.isFile && FileTypes.kind(it.name) == kind && (Prefs.showHidden || !it.name.startsWith(".")) }
        ?.sortedWith(when (Prefs.sortFor(dir.path)) {   // same order as the file list the user tapped in
            1 -> compareByDescending<File> { it.lastModified() }
            2 -> compareByDescending<File> { it.length() }
            3 -> compareBy<File> { FileTypes.ext(it.name) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            else -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }) ?: return listOf(f)
    return if (list.any { it.path == f.path }) list else listOf(f)
}

private fun fmtTime(ms: Long): String {
    if (ms < 0) return "--:--"
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

// ================================================================================================
// 图片：左右滑动切换同目录图片，双指缩放（以手指为中心）、双击放大、动图（GIF / WebP）会动、EXIF 方向正确
// ================================================================================================

object ImageLoad {
    class Loaded(val drawable: Drawable, val w: Int, val h: Int, val animated: Boolean)

    fun load(f: File, maxSide: Int = 4096): Loaded {
        if (Build.VERSION.SDK_INT >= 28) {
            var w = 0; var h = 0
            val d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(f)) { dec, info, _ ->
                w = info.size.width; h = info.size.height
                var s = 1
                while (w / s > maxSide || h / s > maxSide) s *= 2
                if (s > 1) dec.setTargetSampleSize(s)
            }
            return Loaded(d, w, h, d is Animatable)
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) throw java.io.IOException("无法解码此图片")
        var s = 1
        while (o.outWidth / s > maxSide || o.outHeight / s > maxSide) s *= 2
        var b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw java.io.IOException("无法解码此图片")
        val rot = try {
            when (android.media.ExifInterface(f.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
            }
        } catch (_: Exception) { 0f }
        if (rot != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
        return Loaded(BitmapDrawable(io.github.zwsys.yunkit.YunKitApp.app.resources, b), o.outWidth, o.outHeight, false)
    }
}

class ImageScreen(private val f: File, private val name: String = f.name) : Screen() {
    private val files: List<File> = if (f.parentFile?.canRead() == true && !f.path.startsWith(io.github.zwsys.yunkit.YunKitApp.app.cacheDir.path)) siblings(f, Kind.Image) else listOf(f)
    private var chrome by mutableStateOf(true)
    private var zoomed by mutableStateOf(false)
    private val rotation = HashMap<String, Int>()
    private var rotGen by mutableIntStateOf(0)

    @Composable
    override fun Content() {
        val start = files.indexOfFirst { it.path == f.path }.coerceAtLeast(0)
        val pager = rememberPagerState(start) { files.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1, key = { files[it].path }) { i ->
                Page(files[i], i == pager.currentPage)
            }
            val cur = files.getOrNull(pager.currentPage) ?: f
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(end = 4.dp).height(54.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Ic.Back, "返回", { Nav.pop() }, tint = Color.White)
                    Column(Modifier.weight(1f)) {
                        Text(if (files.size == 1) name else cur.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        if (files.size > 1) Text("${pager.currentPage + 1} / ${files.size}", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                    IconBtn(Ic.Refresh, "旋转", { rotation[cur.path] = ((rotation[cur.path] ?: 0) + 90) % 360; rotGen++ }, tint = Color.White)
                    IconBtn(Ic.Info, "信息", { info(cur) }, tint = Color.White)
                    IconBtn(Ic.Open, "用其他应用打开", { MainActivity.openExternal(cur) }, tint = Color.White)
                }
            }
        }
    }

    private fun info(file: File) = Ui.task("正在读取…") {
        val t = io {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            buildString {
                appendLine("名称：${file.name}")
                appendLine("路径：${file.path}")
                appendLine("尺寸：${o.outWidth} × ${o.outHeight}")
                appendLine("大小：${FileOps.size(file.length())}")
                appendLine("类型：${o.outMimeType ?: FileTypes.ext(file.name)}")
                append("修改时间：${FileOps.date(file.lastModified())}")
                try {
                    val e = android.media.ExifInterface(file.path)
                    listOf("拍摄时间" to android.media.ExifInterface.TAG_DATETIME, "相机" to android.media.ExifInterface.TAG_MODEL,
                        "光圈" to android.media.ExifInterface.TAG_F_NUMBER, "曝光" to android.media.ExifInterface.TAG_EXPOSURE_TIME,
                        "ISO" to android.media.ExifInterface.TAG_ISO_SPEED_RATINGS, "焦距" to android.media.ExifInterface.TAG_FOCAL_LENGTH)
                        .forEach { (k, tag) -> e.getAttribute(tag)?.let { append("\n$k：$it") } }
                    FloatArray(2).let { ll -> if (e.getLatLong(ll)) append("\n位置：%.5f, %.5f".format(ll[0], ll[1])) }
                } catch (_: Exception) {}
            }
        }
        Ui.message("图片信息", t)
    }

    @Composable
    private fun Page(file: File, current: Boolean) {
        var loaded by remember { mutableStateOf<ImageLoad.Loaded?>(null) }
        var err by remember { mutableStateOf<String?>(null) }
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(file.path) {
            try { loaded = io { ImageLoad.load(file) } } catch (e: Throwable) { err = Ui.errText(e) }
        }
        LaunchedEffect(current, scale) { if (current) zoomed = scale > 1.01f }
        LaunchedEffect(current) { if (!current) { scale = 1f; offset = Offset.Zero } }
        DisposableEffect(loaded) { onDispose { (loaded?.drawable as? Animatable)?.stop() } }
        @Suppress("UNUSED_EXPRESSION") rotGen
        val rot = rotation[file.path] ?: 0
        Box(Modifier.fillMaxSize()
            .pointerInput(file.path) {
                detectTapGestures(
                    onTap = { chrome = !chrome },
                    onDoubleTap = { p ->
                        if (scale > 1.01f) { scale = 1f; offset = Offset.Zero }
                        else {
                            val ns = 2.5f
                            val c = p - Offset(size.width / 2f, size.height / 2f)
                            offset = clamp(-c * (ns - 1f), ns, size.width.toFloat(), size.height.toFloat()); scale = ns
                        }
                    })
            }
            .pointerInput(file.path) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        val multi = ev.changes.count { it.pressed } >= 2
                        if (multi || scale > 1.01f) {
                            val z = ev.calculateZoom(); val pan = ev.calculatePan(); val c0 = ev.calculateCentroid()
                            val ns = (scale * z).coerceIn(1f, 10f)
                            val c = if (c0 == Offset.Unspecified) Offset.Zero else c0 - Offset(size.width / 2f, size.height / 2f)
                            val no = (offset - c) * (ns / scale) + c + pan
                            scale = ns
                            offset = if (ns <= 1.001f) Offset.Zero else clamp(no, ns, size.width.toFloat(), size.height.toFloat())
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }, contentAlignment = Alignment.Center) {
            val l = loaded
            when {
                err != null -> Centered("无法显示", err)
                l == null -> Loading()
                else -> AndroidView(
                    factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                    update = { iv ->
                        if (iv.drawable !== l.drawable) { iv.setImageDrawable(l.drawable); (l.drawable as? Animatable)?.start() }
                        iv.rotation = rot.toFloat()
                    },
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                )
            }
        }
    }

    private fun clamp(o: Offset, s: Float, w: Float, h: Float): Offset {
        val mx = (w * (s - 1f)) / 2f; val my = (h * (s - 1f)) / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
}

// ================================================================================================
// 视频：ExoPlayer（media3），同目录视频成播放列表，倍速、横屏全屏、记住播放进度
// ================================================================================================

class VideoScreen(private val f: File, private val name: String = f.name) : Screen() {
    private val files = if (f.path.startsWith(io.github.zwsys.yunkit.YunKitApp.app.cacheDir.path)) listOf(f) else siblings(f, Kind.Video)
    private var player: ExoPlayer? = null
    private var title by mutableStateOf(name)
    private var err by mutableStateOf<String?>(null)
    private var full by mutableStateOf(false)
    private var speed by mutableFloatStateOf(1f)

    private var index by mutableIntStateOf(files.indexOfFirst { it.path == f.path }.coerceAtLeast(0))
    private var skipIn by mutableIntStateOf(0)

    /** 播完之后：0 自动播放下一个，1 列表循环，2 单个循环，3 播完停止，4 随机. */
    private val afterModes = listOf("自动播放下一个", "列表循环", "单个循环", "播完这个就停", "随机播放")
    private var after by mutableIntStateOf(Prefs.getInt("video.after", 0))

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun applyAfter(p: ExoPlayer) {
        p.repeatMode = when (after) { 1, 4 -> Player.REPEAT_MODE_ALL; 2 -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
        p.shuffleModeEnabled = after == 4
        p.setPauseAtEndOfMediaItems(after == 3)
    }

    /** Extra subtitle files the user loaded (video path → subtitle files). */
    private val extraSubs = HashMap<String, MutableList<File>>()

    private fun subMime(f: File) = when (io.github.zwsys.yunkit.fs.FileTypes.ext(f.name)) {
        "srt" -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
        "ass", "ssa" -> androidx.media3.common.MimeTypes.TEXT_SSA
        "vtt" -> androidx.media3.common.MimeTypes.TEXT_VTT
        "ttml", "xml", "dfxp" -> androidx.media3.common.MimeTypes.APPLICATION_TTML
        else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
    }

    /** Same-name subtitles next to the video (movie.srt, movie.zh.ass …) plus the ones loaded by hand. */
    /** Subtitle files per folder, listed once (a folder can hold hundreds of videos). */
    private val subDirCache = HashMap<String, List<File>>()

    private fun subsFor(v: File): List<File> {
        val base = v.nameWithoutExtension
        val dir = v.parentFile
        val subs = if (dir == null) emptyList() else subDirCache.getOrPut(dir.path) {
            (dir.list() ?: emptyArray()).filter { io.github.zwsys.yunkit.fs.FileTypes.ext(it) in SUB_EXTS }.map { File(dir, it) }
        }
        val auto = subs.filter { s -> s.nameWithoutExtension == base || s.name.startsWith("$base.") }
        return (auto + extraSubs[v.path].orEmpty()).distinctBy { it.path }
    }

    private fun item(v: File): MediaItem = MediaItem.Builder().setUri(android.net.Uri.fromFile(v)).setMediaId(v.path)
        .setSubtitleConfigurations(subsFor(v).mapIndexed { i, s ->
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(s)).setMimeType(subMime(s))
                .setLabel(s.name.removePrefix(v.nameWithoutExtension).trimStart('.').ifEmpty { s.name })
                .setLanguage(Regex("\\.(zh|chs|cht|sc|tc|en|eng|ja|jp|ko)\\.").find(s.name.lowercase())?.groupValues?.get(1))
                .setSelectionFlags(if (i == 0) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0).build()
        }).build()

    private fun items() = files.map { item(it) }

    /** Adds a subtitle file to the current video and keeps playing from the same spot. */
    private fun addSubtitle(s: File) {
        val p = player ?: return
        val v = File(p.currentMediaItem?.mediaId ?: return)
        extraSubs.getOrPut(v.path) { mutableListOf() }.add(0, s)
        val pos = p.currentPosition; val idx = p.currentMediaItemIndex
        p.replaceMediaItem(idx, item(v)); p.seekTo(idx, pos); p.prepare(); p.play()
        Ui.toast("已加载字幕：" + s.name)
    }

    private fun subtitleMenu() {
        val v = player?.currentMediaItem?.mediaId?.let { File(it) } ?: return
        val have = subsFor(v)
        Ui.choose("字幕" + if (have.isNotEmpty()) "（已有 ${have.size} 个，点播放器上的 CC 切换）" else "", listOf("加载字幕文件…", "在线搜索字幕…", "字幕设置说明")) { i ->
            when (i) {
                0 -> Nav.push(PickFileScreen("选择字幕文件", start = v.parentFile ?: storageRoot, accept = { io.github.zwsys.yunkit.fs.FileTypes.ext(it.name) in SUB_EXTS }) { addSubtitle(it) })
                1 -> SubtitleSearch.open(v) { addSubtitle(it) }
                else -> Ui.message("字幕", "• 和视频同名的字幕（电影.srt、电影.zh.ass）会自动加载\n• 支持 SRT、ASS / SSA（基础样式）、WebVTT、TTML\n• 在线搜索需要你自己在 射手网（伪）assrt.net 或 OpenSubtitles 免费注册拿一个 Token / API Key，填一次就行")
            }
        }
    }

    private fun pip() {
        val a = MainActivity.activity() ?: return
        if (Build.VERSION.SDK_INT < 26) { Ui.toast("Android 8 以上才支持画中画"); return }
        val fmt = player?.videoSize
        val ratio = if (fmt != null && fmt.width > 0 && fmt.height > 0) android.util.Rational(fmt.width, fmt.height).let {
            val r = fmt.width.toFloat() / fmt.height; if (r > 2.39f) android.util.Rational(239, 100) else if (r < 0.42f) android.util.Rational(42, 100) else it } else android.util.Rational(16, 9)
        try { a.enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(ratio).build()) } catch (e: Exception) { Ui.toast("这台手机不支持画中画") }
    }

    /** Called by MainActivity when the app goes to the background. */
    fun onAppStop() {
        val p = player ?: return
        if (MainActivity.inPip) return
        if (Prefs.getBool("video.bg", false) && p.isPlaying) BgPlayService.start(title) else p.pause()
    }
    fun onAppUserLeave() {
        val p = player ?: return
        if (Prefs.getBool("video.autoPip", false) && p.isPlaying) pip()
    }

    private fun ensurePlayer(): ExoPlayer = player ?: buildPlayer().also { p ->
        player = p
        p.setMediaItems(items(), index, Prefs.getInt("vpos:" + files[index].path, 0).toLong())
        p.addListener(listener)
        applyAfter(p)
        p.prepare(); p.playWhenReady = true
    }

    private fun savePosOf(id: String?, pos: Long, dur: Long) {
        id ?: return
        Prefs.putInt("vpos:$id", if (dur > 0 && pos > dur - 5000) 0 else pos.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            title = mediaItem?.mediaId?.let { File(it).name } ?: name; err = null; skipIn = 0
            val p = player ?: return
            index = p.currentMediaItemIndex
            // Jumping to another video (next / previous / playlist) resumes where that one was left off.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                val saved = mediaItem?.mediaId?.let { Prefs.getInt("vpos:$it", 0) } ?: 0
                if (saved > 3000) p.seekTo(saved.toLong())
            }
        }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                val id = oldPosition.mediaItem?.mediaId
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) savePosOf(id, 0, 0) else savePosOf(id, oldPosition.positionMs, player?.let { if (it.duration > 0) it.duration else 0 } ?: 0)
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            // In auto-play mode a video the phone can't decode shouldn't stop the whole folder: skip it after a few seconds.
            val p = player
            if (p != null && after != 2 && after != 3 && (p.hasNextMediaItem())) {
                skipIn = 4
                Ui.scope.launch {
                    while (skipIn > 0) { kotlinx.coroutines.delay(1000); if (skipIn > 0) skipIn-- ; if (skipIn == 0) break }
                    if (err != null && player === p) { p.seekToNextMediaItem(); p.prepare(); p.play() }
                }
            }
            err = "无法播放：" + when (error.errorCode) {
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES, PlaybackException.ERROR_CODE_DECODING_FAILED -> "本机解码器解不了这个视频"
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "不支持这种封装格式（如 rmvb / wmv）或文件已损坏"
                else -> error.errorCodeName
            }
        }
    }

    /** 解码方式：0 自动，1 硬件优先，2 仅硬件（强制硬解），3 软件优先. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        val ctx = io.github.zwsys.yunkit.YunKitApp.app
        val mode = Prefs.getInt("video.dec", 0)
        val sel = androidx.media3.exoplayer.mediacodec.MediaCodecSelector { mime, secure, tunnel ->
            val l = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunnel)
            when (mode) {
                1 -> l.sortedByDescending { it.hardwareAccelerated }
                2 -> l.filter { it.hardwareAccelerated }.ifEmpty { l }
                3 -> l.sortedBy { it.hardwareAccelerated }
                else -> l
            }
        }
        val rf = androidx.media3.exoplayer.DefaultRenderersFactory(ctx).setMediaCodecSelector(sel).setEnableDecoderFallback(true)
        val ts = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(ctx).apply {
            parameters = buildUponParameters().setExceedRendererCapabilitiesIfNecessary(true).setExceedVideoConstraintsIfNecessary(true).build()
        }
        return ExoPlayer.Builder(ctx, rf).setTrackSelector(ts).build()
    }

    private fun decoderMenu() {
        val modes = listOf("自动", "硬件优先", "仅硬件（强制硬解）", "软件优先")
        val cur = Prefs.getInt("video.dec", 0)
        Ui.choose("解码方式（当前：${modes[cur]}）", modes.map { "解码：$it" } + "解码器检测（看是哪一项不支持）") { i ->
            if (i == modes.size) { player?.currentMediaItem?.mediaId?.let { Nav.push(CodecCheckScreen(File(it))) }; return@choose }
            Prefs.putInt("video.dec", i)
            val p = player ?: return@choose
            val idx = p.currentMediaItemIndex; val pos = p.currentPosition
            savePos(); p.release(); player = null; err = null
            val np = buildPlayer(); player = np
            np.setMediaItems(items(), idx, pos)
            np.addListener(listener); applyAfter(np); np.prepare(); np.playWhenReady = true
            view?.player = np
            Ui.toast("已切换为：${modes[i]}")
        }
    }

    private var view: PlayerView? = null

    private fun savePos() {
        val p = player ?: return
        val id = p.currentMediaItem?.mediaId ?: return
        val pos = p.currentPosition; val dur = p.duration
        // near the end counts as finished: start from the top next time
        Prefs.putInt("vpos:$id", if (dur > 0 && pos > dur - 5000) 0 else pos.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }

    override fun onClose() {
        savePos(); player?.release(); player = null; view = null
        fullscreen(false)
        if (current === this) current = null
        BgPlayService.stop()
    }

    init { current = this }

    companion object {
        var current: VideoScreen? = null
        val SUB_EXTS = setOf("srt", "ass", "ssa", "vtt", "ttml", "dfxp")
    }

    override fun onBack(): Boolean { if (full) { fullscreen(false); return true }; return false }

    private fun fullscreen(on: Boolean) {
        full = on
        val a = MainActivity.activity() ?: return
        a.requestedOrientation = if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val c = androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView)
        c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()) else c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    @Composable
    override fun Content() {
        val p = remember { ensurePlayer() }
        DisposableEffect(Unit) { onDispose { player?.pause() } }
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            if (!full && !MainActivity.inPip) Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Back, "返回", { Nav.pop() }, tint = Color.White)
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, raw = true)
                    if (files.size > 1) Text("${index + 1} / ${files.size} · ${afterModes[after]}", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1,
                        modifier = Modifier.clickable { playlist() })
                }
                if (files.size > 1) IconBtn(Ic.List, "播放列表", { playlist() }, tint = Color.White)
                Text("${speed}x", color = Color.White, fontSize = 13.sp, modifier = Modifier.clickable { pickSpeed() }.padding(10.dp))
                Text("字幕", color = Color.White, fontSize = 13.sp, modifier = Modifier.clickable { subtitleMenu() }.padding(8.dp))
                Text("解码", color = Color.White, fontSize = 13.sp, modifier = Modifier.clickable { decoderMenu() }.padding(8.dp))
                IconBtn(Ic.More, "更多", { videoMore() }, tint = Color.White)
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                AndroidView(factory = { ctx ->
                    PlayerView(ctx).apply {
                        view = this
                        this.player = player ?: p
                        setShowNextButton(files.size > 1); setShowPreviousButton(files.size > 1)
                        setShowSubtitleButton(true)
                        keepScreenOn = true
                        setFullscreenButtonClickListener { on -> fullscreen(on) }
                    }
                }, modifier = Modifier.fillMaxSize())
                err?.let { e ->
                    Column(Modifier.background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(e, color = Color.White, fontSize = 14.sp)
                        if (skipIn > 0) Text("$skipIn 秒后播放下一个", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp).clickable { skipIn = 0 })
                        Spacer(Modifier.height(10.dp))
                        Row {
                            if (index < files.size - 1) Text("下一个", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { go(index + 1) }.padding(6.dp))
                            Text("解码器检测", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { player?.currentMediaItem?.mediaId?.let { Nav.push(CodecCheckScreen(File(it))) } }.padding(6.dp))
                            Text("换解码方式", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { decoderMenu() }.padding(6.dp))
                            Text("其他应用", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable { player?.currentMediaItem?.mediaId?.let { MainActivity.openExternal(File(it)) } }.padding(6.dp))
                        }
                    }
                }
            }
        }
    }

    private fun go(i: Int) {
        val p = player ?: return
        if (i !in files.indices) return
        savePos(); err = null; skipIn = 0
        p.seekTo(i, Prefs.getInt("vpos:" + files[i].path, 0).toLong()); p.prepare(); p.play()
    }

    /** 播放列表：同一文件夹里的视频（按文件列表的排序），点一个直接播；顶上是「播完之后」怎么办。 */
    private fun playlist() {
        val opts = listOf("播完之后：${afterModes[after]}") + files.mapIndexed { i, x ->
            (if (i == index) "▶ " else "${i + 1}. ") + x.name + Prefs.getInt("vpos:" + x.path, 0).let { if (it > 3000) "（看到 ${fmtTime(it.toLong())}）" else "" }
        }
        Ui.choose("播放列表 · ${index + 1} / ${files.size}", opts) { i ->
            if (i == 0) Ui.choose("播完之后", afterModes.mapIndexed { k, m -> (if (k == after) "✓ " else "") + m }) { k ->
                after = k; Prefs.putInt("video.after", k); player?.let { applyAfter(it) }; Ui.toast(afterModes[k])
            } else go(i - 1)
        }
    }

    private fun videoMore() {
        val bg = Prefs.getBool("video.bg", false); val ap = Prefs.getBool("video.autoPip", false)
        Ui.choose("更多", listOf("画中画（小窗播放）", (if (bg) "✓ " else "") + "后台继续播放（锁屏 / 切走还有声音）", (if (ap) "✓ " else "") + "按 Home 键自动进入画中画", "解码器检测", "用其他应用打开")) { i ->
            when (i) {
                0 -> pip()
                1 -> { Prefs.putBool("video.bg", !bg); Ui.toast(if (!bg) "已开启后台播放" else "已关闭后台播放") }
                2 -> { Prefs.putBool("video.autoPip", !ap); Ui.toast(if (!ap) "已开启自动画中画" else "已关闭自动画中画") }
                3 -> player?.currentMediaItem?.mediaId?.let { Nav.push(CodecCheckScreen(File(it))) }
                else -> player?.currentMediaItem?.mediaId?.let { MainActivity.openExternal(File(it)) }
            }
        }
    }

    private fun pickSpeed() {
        val sp = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        Ui.choose("播放速度", sp.map { "${it}x" }) { i -> speed = sp[i]; player?.setPlaybackSpeed(sp[i]) }
    }
}

// ================================================================================================
// 音乐：后台播放（MediaSessionService + 通知栏控制），同目录成歌单，封面 / 标题 / 歌手，循环与随机
// ================================================================================================

class AudioScreen(private val f: File, private val name: String = f.name) : Screen() {
    private val files = if (f.path.startsWith(io.github.zwsys.yunkit.YunKitApp.app.cacheDir.path)) listOf(f) else siblings(f, Kind.Audio)
    private var controller by mutableStateOf<MediaController?>(null)
    private var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var err by mutableStateOf<String?>(null)
    private var title by mutableStateOf(name.substringBeforeLast('.'))
    private var artist by mutableStateOf("")
    private var art by mutableStateOf<ImageBitmap?>(null)
    private var playing by mutableStateOf(false)
    private var index by mutableIntStateOf(0)
    private var pos by mutableLongStateOf(0L)
    private var dur by mutableLongStateOf(0L)
    private var repeat by mutableIntStateOf(Player.REPEAT_MODE_ALL)
    private var shuffle by mutableStateOf(false)
    private var dragging by mutableStateOf<Float?>(null)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
        override fun onPlayerError(error: PlaybackException) { err = "无法播放：" + error.errorCodeName }
    }

    private fun sync(p: Player) {
        playing = p.isPlaying; index = p.currentMediaItemIndex; dur = p.duration.coerceAtLeast(0); pos = p.currentPosition
        repeat = p.repeatMode; shuffle = p.shuffleModeEnabled
        val md = p.mediaMetadata
        val id = p.currentMediaItem?.mediaId
        title = md.title?.toString() ?: id?.let { File(it).nameWithoutExtension } ?: title
        artist = listOfNotNull(md.artist?.toString(), md.albumTitle?.toString()).joinToString(" · ")
    }

    private fun connect() {
        if (future != null) return
        if (Build.VERSION.SDK_INT >= 33) MainActivity.activity()?.let { a ->
            if (a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        val fu = PlaybackService.connect(); future = fu
        fu.addListener({
            try {
                val c = fu.get(); controller = c
                c.addListener(listener)
                val start = files.indexOfFirst { it.path == f.path }.coerceAtLeast(0)
                // Tapping the song that is already playing just reopens the player.
                if (c.currentMediaItem?.mediaId != f.path) {
                    c.setMediaItems(files.map { PlaybackService.item(it) }, start, 0L)
                    c.repeatMode = Player.REPEAT_MODE_ALL
                    c.prepare()
                }
                c.play()
                sync(c)
            } catch (e: Throwable) { err = Ui.errText(e) }
        }, androidx.core.content.ContextCompat.getMainExecutor(io.github.zwsys.yunkit.YunKitApp.app))
    }

    override fun onClose() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null; controller = null
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { connect() }
        LaunchedEffect(Unit) { while (true) { controller?.let { if (dragging == null) pos = it.currentPosition; dur = it.duration.coerceAtLeast(0) }; delay(500) } }
        LaunchedEffect(Unit) {
            snapshotFlow { controller?.currentMediaItem?.mediaId to index }.collect { (id, _) ->
                art = id?.let { p -> io { cover(File(p)) } }
            }
        }
        val c = controller
        Column(Modifier.fillMaxSize().background(C.Bg)) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Back, "返回", { Nav.pop() })
                Text("音乐播放", fontSize = 16.sp, color = C.Text, modifier = Modifier.weight(1f))
                IconBtn(Ic.Close, "停止并关闭", { c?.stop(); c?.clearMediaItems(); Nav.pop() })
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(0.72f).aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(C.Fill), contentAlignment = Alignment.Center) {
                    val a = art
                    if (a != null) Image(a, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else androidx.compose.material3.Icon(Ic.Audio, null, tint = C.Blue, modifier = Modifier.size(72.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text(title, fontSize = 19.sp, color = C.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (artist.isNotEmpty()) Text(artist, fontSize = 13.sp, color = C.Text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                err?.let { Text(it, fontSize = 12.sp, color = C.Red, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(14.dp))
                val shown = dragging?.let { (it * dur).toLong() } ?: pos
                top.yukonga.miuix.kmp.basic.Slider(
                    if (dur > 0) (shown.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                    { dragging = it },
                    Modifier.fillMaxWidth(), true, 0f..1f, 0,
                    { dragging?.let { v -> c?.seekTo((v * dur).toLong()) }; dragging = null },
                )
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(fmtTime(shown), fontSize = 11.sp, color = C.Text3, modifier = Modifier.weight(1f))
                    Text(fmtTime(dur), fontSize = 11.sp, color = C.Text3)
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Text(when (repeat) { Player.REPEAT_MODE_ONE -> "单曲"; Player.REPEAT_MODE_ALL -> "列表"; else -> "顺序" }, fontSize = 13.sp, color = C.Blue,
                        modifier = Modifier.clickable { c?.repeatMode = when (repeat) { Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF; else -> Player.REPEAT_MODE_ALL } }.padding(8.dp))
                    IconBtn(Ic.Prev, "上一首", { c?.seekToPrevious() })
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(32.dp)).background(C.Blue).clickable { if (c?.isPlaying == true) c.pause() else c?.play() }, contentAlignment = Alignment.Center) {
                        Text(if (playing) "❚❚" else "▶", color = Color.White, fontSize = 22.sp)
                    }
                    IconBtn(Ic.Play, "下一首", { c?.seekToNext() })
                    Text(if (shuffle) "随机" else "不随机", fontSize = 13.sp, color = if (shuffle) C.Blue else C.Text3,
                        modifier = Modifier.clickable { c?.shuffleModeEnabled = !shuffle }.padding(8.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            if (files.size > 1) {
                Text("播放列表 · ${files.size} 首", fontSize = 13.sp, color = C.Text2, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                val ls = rememberLazyListState(index.coerceAtLeast(0))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = ls) {
                    itemsIndexed(files, key = { _, it -> it.path }) { i, it ->
                        Text(it.nameWithoutExtension, fontSize = 14.sp, color = if (i == index) C.Blue else C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { c?.seekTo(i, 0L); c?.play() }.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                }
            }
            Spacer(Modifier.navigationBarsPadding())
        }
    }

    private fun cover(f: File): ImageBitmap? = try {
        MediaMetadataRetriever().run {
            try { setDataSource(f.path); embeddedPicture?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap() } }
            finally { release() }
        }
    } catch (_: Throwable) { null }
}

// ================================================================================================
// 解码器检测
// ================================================================================================

class CodecCheckScreen(private val f: File) : Screen() {
    private var report by mutableStateOf<io.github.zwsys.yunkit.media.CodecCheck.Report?>(null)
    private var err by mutableStateOf<String?>(null)

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { if (report == null) try { report = io { io.github.zwsys.yunkit.media.CodecCheck.analyze(f) } } catch (e: Throwable) { err = Ui.errText(e) } }
        io.github.zwsys.yunkit.ui.Page("解码器检测", f.name) { mod ->
            val r = report
            when {
                err != null -> Centered("检测失败", err)
                r == null -> Loading("正在分析…")
                else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().then(mod)) {
                    item {
                        val bad = r.checks.any { it.ok == false }
                        Column(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (bad) C.Red.copy(alpha = 0.10f) else Color(0x1A34C759)).padding(14.dp)) {
                            Text(if (bad) "有不支持的项目" else "看起来都支持", fontSize = 16.sp, color = if (bad) C.Red else Color(0xFF1E9E4A))
                            Spacer(Modifier.height(4.dp))
                            Text(r.verdict, fontSize = 13.sp, color = C.Text)
                        }
                        Text("时长 ${fmtTime(r.durationUs / 1000)} · 大小 ${FileOps.size(r.file.length())}", fontSize = 12.sp, color = C.Text3, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    items(r.checks.size) { i ->
                        val c = r.checks[i]
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                            Text(when (c.ok) { true -> "✓"; false -> "✗"; else -> "•" }, fontSize = 16.sp,
                                color = when (c.ok) { true -> Color(0xFF1E9E4A); false -> C.Red; else -> C.Text3 }, modifier = Modifier.width(22.dp))
                            Column(Modifier.weight(1f)) {
                                Row { Text(c.item, fontSize = 14.sp, color = C.Text, modifier = Modifier.weight(1f)); Text(c.need, fontSize = 13.sp, color = C.Text2) }
                                Text(c.detail, fontSize = 12.sp, color = if (c.ok == false) C.Red else C.Text3)
                            }
                        }
                    }
                    item {
                        Text("本机可用的解码器", fontSize = 13.sp, color = C.Text2, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                        r.decoders.distinct().forEach { Text(it, fontSize = 12.sp, color = C.Text3, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
                        Text("怎么办：\n• 档次 / 位深、分辨率、帧率、码率不支持：硬件确实解不了，可以在播放器右上角「解码」里试「仅硬件」，不行就要软件解码（以后的可选插件）或转成 1080p / 8-bit。\n• 只有「系统综合判断」是 ✗、其他都 ✓：很可能是厂商声明保守，试试「仅硬件」。\n• 音频不支持：有画面没声音，可用其他播放器或把音轨转成 AAC。",
                            fontSize = 12.sp, color = C.Text2, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}

class DecodersScreen : Screen() {
    private var list by mutableStateOf<List<Pair<String, String>>?>(null)
    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { list = io { io.github.zwsys.yunkit.media.CodecCheck.allDecoders() } }
        io.github.zwsys.yunkit.ui.Page("本机解码器", list?.let { "${it.size} 项" }) { mod ->
            val l = list
            if (l == null) Loading() else androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().then(mod)) {
                items(l.size) { i ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(l[i].first, fontSize = 14.sp, color = C.Text)
                        Text(l[i].second, fontSize = 11.sp, color = C.Text3)
                    }
                }
            }
        }
    }
}
