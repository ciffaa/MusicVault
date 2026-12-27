package com.local.musicvault.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.local.musicvault.model.AudioTrack

class PlayerController(context: Context) {
    val player: ExoPlayer = ExoPlayer.Builder(context).build()

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int, shuffle: Boolean) {
        val items = tracks.map { MediaItem.fromUri(it.uri) }
        player.shuffleModeEnabled = shuffle
        player.setMediaItems(items, startIndex, 0L)
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun toggleShuffle(): Boolean {
        val next = !player.shuffleModeEnabled
        player.shuffleModeEnabled = next
        return next
    }

    fun next() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    fun previous() {
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
    }

    fun release() {
        player.release()
    }

    fun addListener(listener: Player.Listener) {
        player.addListener(listener)
    }
}
