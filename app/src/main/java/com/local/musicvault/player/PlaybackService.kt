package com.local.musicvault.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.Equalizer
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.local.musicvault.MainActivity

object EqualizerManager {
    private var equalizer: Equalizer? = null
    private var currentSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private val savedLevels = mutableMapOf<Short, Short>()

    @Synchronized
    fun attach(sessionId: Int) {
        if (sessionId == 0 || sessionId == C.AUDIO_SESSION_ID_UNSET) return
        if (currentSessionId == sessionId && equalizer != null) return
        runCatching {
            equalizer?.release()
            val eq = Equalizer(0, sessionId).apply {
                enabled = true
                savedLevels.forEach { (band, level) ->
                    runCatching { setBandLevel(band, level) }
                }
            }
            equalizer = eq
            currentSessionId = sessionId
        }
    }

    @Synchronized
    fun getBands(): List<PlayerController.EqBand> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            val count = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            (0 until count).map { idx ->
                val band = idx.toShort()
                PlayerController.EqBand(
                    index = band,
                    centerFreqHz = eq.getCenterFreq(band) / 1000,
                    levelMb = eq.getBandLevel(band),
                    minMb = range[0],
                    maxMb = range[1]
                )
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun setBandLevel(band: Short, levelMb: Short) {
        savedLevels[band] = levelMb
        runCatching {
            equalizer?.enabled = true
            equalizer?.setBandLevel(band, levelMb)
        }
    }

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        currentSessionId = C.AUDIO_SESSION_ID_UNSET
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                EqualizerManager.attach(audioSessionId)
            }
        })
        EqualizerManager.attach(exoPlayer.audioSessionId)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (
            player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        EqualizerManager.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
