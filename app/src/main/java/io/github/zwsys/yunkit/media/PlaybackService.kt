package io.github.zwsys.yunkit.media

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import io.github.zwsys.yunkit.YunKitApp
import java.io.File

/**
 * Background music: one ExoPlayer inside a MediaSessionService, so playback keeps going with the screen
 * off and shows the system media notification / lock-screen controls. Local files only (no network).
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        fun item(f: File): MediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(f)).setMediaId(f.path)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(f.nameWithoutExtension).setDisplayTitle(f.nameWithoutExtension).build())
            .build()

        fun connect(): ListenableFuture<MediaController> {
            val app = YunKitApp.app
            return MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        }

        val direct = MoreExecutors.directExecutor()
    }
}
