package io.github.zwsys.yunkit.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import io.github.zwsys.yunkit.YunKitApp
import io.github.zwsys.yunkit.fs.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Per-type glyph + small accent colour for file rows. Colours tint the icon only, never the row. */
object FileIcons {
    fun icon(k: Kind): ImageVector = when (k) {
        Kind.Dir -> Ic.Folder
        Kind.Text -> Ic.FileText
        Kind.Code -> Ic.FileCode
        Kind.Html -> Ic.Html
        Kind.Image -> Ic.Image
        Kind.Video -> Ic.Video
        Kind.Audio -> Ic.Audio
        Kind.Pdf -> Ic.Pdf
        Kind.Font -> Ic.Font
        Kind.Lib -> Ic.Lib
        Kind.Apk -> Ic.Android
        Kind.Dex -> Ic.Dex
        Kind.Archive -> Ic.Archive
        Kind.Keystore -> Ic.Key
        Kind.Doc -> Ic.Doc
        Kind.Slides -> Ic.Slides
        Kind.Sheet -> Ic.Sheet
        Kind.Ebook -> Ic.Book
        Kind.Other -> Ic.File
    }

    fun color(k: Kind): Color = when (k) {
        Kind.Dir -> Color(0xFF3482FF)     // Miuix blue
        Kind.Image -> Color(0xFF2DA44E)     // green
        Kind.Video -> Color(0xFFD9480F)     // orange-red
        Kind.Audio -> Color(0xFFC2255C)     // magenta
        Kind.Archive -> Color(0xFFD08700)   // amber
        Kind.Apk -> Color(0xFF3DDC84)       // Android green
        Kind.Dex -> Color(0xFF7048E8)       // violet
        Kind.Text -> Color(0xFF646A73)      // gray
        Kind.Code -> Color(0xFF0B7285)      // teal
        Kind.Html -> Color(0xFFE8590C)      // orange
        Kind.Pdf -> Color(0xFFD1242F)       // red
        Kind.Font -> Color(0xFF5C7CFA)      // indigo
        Kind.Lib -> Color(0xFF6E5494)       // plum
        Kind.Keystore -> Color(0xFFBF8700)  // gold
        Kind.Doc -> Color(0xFF2B6CD9)       // word blue
        Kind.Slides -> Color(0xFFD24726)    // ppt orange
        Kind.Sheet -> Color(0xFF1E7B45)     // excel green
        Kind.Ebook -> Color(0xFF9C5B2E)     // leather brown
        Kind.Other -> Color(0xFF8F959E)     // neutral
    }
}

/**
 * Launcher icons of APK files on disk, parsed with PackageManager off the main thread.
 * Cached by path + mtime + size (LRU, 200 entries, bitmaps capped at 96 px); failures are remembered too.
 */
object ApkIcons {
    private const val PX = 96
    private val cache = LruCache<String, ImageBitmap>(200)
    private val failed = LruCache<String, Boolean>(400)
    private val gate = Semaphore(2)

    private fun key(f: File) = "${f.absolutePath}|${f.lastModified()}|${f.length()}"

    fun cached(f: File): ImageBitmap? = cache.get(key(f))

    suspend fun load(f: File): ImageBitmap? {
        val k = key(f)
        cache.get(k)?.let { return it }
        if (failed.get(k) != null) return null
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                cache.get(k) ?: try {
                    val bmp = decode(f.absolutePath)
                    if (bmp == null) { failed.put(k, true); null } else { cache.put(k, bmp); bmp }
                } catch (_: Throwable) { failed.put(k, true); null }
            }
        }
    }

    /** Same, for an installed package's base APK (sourceDir); used by the installed-apps list. */
    suspend fun loadInstalled(ai: android.content.pm.ApplicationInfo): ImageBitmap? {
        val k = "pkg:${ai.packageName}|${ai.sourceDir}"
        cache.get(k)?.let { return it }
        if (failed.get(k) != null) return null
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                try {
                    val d = ai.loadIcon(YunKitApp.app.packageManager)
                    val b = toBitmap(d)
                    if (b == null) { failed.put(k, true); null } else { cache.put(k, b); b }
                } catch (_: Throwable) { failed.put(k, true); null }
            }
        }
    }

    private fun decode(path: String): ImageBitmap? {
        val pm = YunKitApp.app.packageManager
        val info = pm.getPackageArchiveInfo(path, 0) ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = path
        ai.publicSourceDir = path
        if (ai.icon == 0) return null   // no icon declared: keep the generic glyph instead of the system default
        return toBitmap(ai.loadIcon(pm))
    }

    private fun toBitmap(d: android.graphics.drawable.Drawable?): ImageBitmap? {
        if (d == null) return null
        val w = d.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(PX) ?: PX
        val h = d.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(PX) ?: PX
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return bmp.asImageBitmap()
    }
}

/**
 * Row icon: coloured per-type glyph; for an .apk file on disk the app's own launcher icon once it resolves
 * (the generic glyph stays as placeholder and fallback).
 */
/**
 * Thumbnails of images and videos on disk (decoded at ≤ 160 px, video frame near the start), cached by path + mtime + size.
 */
object Thumbs {
    private const val PX = 160
    private val cache = LruCache<String, ImageBitmap>(300)
    private val failed = LruCache<String, Boolean>(600)
    private val gate = Semaphore(3)
    private fun key(f: File) = "${f.absolutePath}|${f.lastModified()}|${f.length()}"
    fun cached(f: File): ImageBitmap? = cache.get(key(f))

    suspend fun load(f: File, video: Boolean): ImageBitmap? {
        val k = key(f)
        cache.get(k)?.let { return it }
        if (failed.get(k) != null || !f.canRead()) return null
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                cache.get(k) ?: try {
                    val b = if (video) video(f) else image(f)
                    if (b == null) { failed.put(k, true); null } else b.asImageBitmap().also { cache.put(k, it) }
                } catch (_: Throwable) { failed.put(k, true); null }
            }
        }
    }

    private fun image(f: File): Bitmap? {
        if (android.os.Build.VERSION.SDK_INT >= 29) try {
            return android.media.ThumbnailUtils.createImageThumbnail(f, android.util.Size(PX, PX), null)
        } catch (_: Throwable) {}
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var s = 1; while (o.outWidth / (s * 2) >= PX && o.outHeight / (s * 2) >= PX) s *= 2
        return android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun video(f: File): Bitmap? {
        if (android.os.Build.VERSION.SDK_INT >= 29) try {
            return android.media.ThumbnailUtils.createVideoThumbnail(f, android.util.Size(PX, PX), null)
        } catch (_: Throwable) {}
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            val b = if (android.os.Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, PX, PX) else r.frameAtTime
            b
        } finally { try { r.release() } catch (_: Throwable) {} }
    }
}

@Composable
fun FileIcon(kind: Kind, file: File?, size: Dp, stamp: Long = 0L, tint: Color = FileIcons.color(kind)) {
    if ((kind == Kind.Image || kind == Kind.Video) && file != null && io.github.zwsys.yunkit.fs.Prefs.thumbs) {
        var bmp by remember(file.path, stamp) { mutableStateOf(Thumbs.cached(file)) }
        LaunchedEffect(file.path, stamp) { if (bmp == null) bmp = Thumbs.load(file, kind == Kind.Video) }
        val b = bmp
        if (b != null) {
            androidx.compose.foundation.layout.Box(Modifier.size(size), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Image(b, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(size).clip(androidx.compose.foundation.shape.RoundedCornerShape(size / 6)))
                if (kind == Kind.Video) Icon(FileIcons.icon(Kind.Video), null, tint = Color.White, modifier = Modifier.size(size * 0.42f))
            }
            return
        }
    }
    if (kind == Kind.Apk && file != null) {
        var bmp by remember(file.path, stamp) { mutableStateOf(ApkIcons.cached(file)) }
        LaunchedEffect(file.path, stamp) { if (bmp == null) bmp = ApkIcons.load(file) }
        val b = bmp
        if (b != null) { Image(b, null, modifier = Modifier.size(size)); return }
    }
    Icon(FileIcons.icon(kind), null, tint = tint, modifier = Modifier.size(size))
}
