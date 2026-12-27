package com.local.musicvault.player

import android.content.Context
import android.media.audiofx.Equalizer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.local.musicvault.model.AudioTrack

class PlayerController(context: Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private var equalizer: Equalizer? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                setupEqualizer(audioSessionId)
            }
        })
        if (player.audioSessionId != 0) {
            setupEqualizer(player.audioSessionId)
        }
    }

    private fun setupEqualizer(sessionId: Int) {
        runCatching {
            equalizer?.release()
            equalizer = Equalizer(0, sessionId).apply { enabled = true }
        }
    }

    fun getEqualizerBands(): List<EqBand> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            val count = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            (0 until count).map { idx ->
                EqBand(
                    index = idx.toShort(),
                    centerFreqHz = eq.getCenterFreq(idx.toShort()) / 1000,
                    levelMb = eq.getBandLevel(idx.toShort()),
                    minMb = range[0],
                    maxMb = range[1]
                )
            }
        }.getOrDefault(emptyList())
    }

    fun setBandLevel(band: Short, levelMb: Short) {
        runCatching {
            equalizer?.enabled = true
            equalizer?.setBandLevel(band, levelMb)
        }
    }

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int, shuffle: Boolean) {
        val items = tracks.map { track ->
            MediaItem.Builder()
                .setUri(track.uri)
                .setMediaId(track.id.toString())
                .build()
        }
        player.shuffleModeEnabled = shuffle
        player.setMediaItems(items, startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0L)
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)

    fun durationMs(): Long {
        val d = player.duration
        return if (d > 0L) d else 0L
    }

    fun toggleShuffle(): Boolean {
        val next = !player.shuffleModeEnabled
        player.shuffleModeEnabled = next
        return next
    }

    fun cycleRepeatMode(): Int {
        val next = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player.repeatMode = next
        return next
    }

    fun next() {
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else if (player.mediaItemCount > 0) {
            player.seekTo(0, 0L)
        }
    }

    fun previous() {
        if (player.currentPosition > 3500L) {
            player.seekTo(0L)
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        player.release()
    }

    fun addListener(listener: Player.Listener) {
        player.addListener(listener)
    }

    data class EqBand(
        val index: Short,
        val centerFreqHz: Int,
        val levelMb: Short,
        val minMb: Short,
        val maxMb: Short
    )
}
