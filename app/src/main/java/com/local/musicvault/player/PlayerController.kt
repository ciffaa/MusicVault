package com.local.musicvault.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.local.musicvault.model.AudioTrack

class PlayerController(context: Context) {

    private val appContext = context.applicationContext
    private val controllerFuture: ListenableFuture<MediaController>
    private var mediaController: MediaController? = null

    private val listeners = mutableSetOf<Player.Listener>()
    private val onConnectedCallbacks = mutableSetOf<() -> Unit>()
    private var pendingQueue: Triple<List<AudioTrack>, Int, Boolean>? = null

    init {
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java)
        )
        controllerFuture = MediaController.Builder(appContext, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                runCatching {
                    val controller = controllerFuture.get()
                    mediaController = controller
                    listeners.forEach { controller.addListener(it) }
                    pendingQueue?.let { (tracks, startIndex, shuffle) ->
                        playQueueInternal(controller, tracks, startIndex, shuffle)
                        pendingQueue = null
                    }
                    onConnectedCallbacks.toList().forEach { it() }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun getEqualizerBands(): List<EqBand> = EqualizerManager.getBands()

    fun setBandLevel(band: Short, levelMb: Short) {
        EqualizerManager.setBandLevel(band, levelMb)
    }

    fun playQueue(tracks: List<AudioTrack>, startIndex: Int, shuffle: Boolean) {
        val controller = mediaController
        if (controller == null) {
            pendingQueue = Triple(tracks, startIndex, shuffle)
            return
        }
        playQueueInternal(controller, tracks, startIndex, shuffle)
    }

    private fun playQueueInternal(
        controller: MediaController,
        tracks: List<AudioTrack>,
        startIndex: Int,
        shuffle: Boolean
    ) {
        val items = tracks.map { track ->
            val metadata = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                .build()
            MediaItem.Builder()
                .setUri(track.uri)
                .setMediaId(track.id.toString())
                .setMediaMetadata(metadata)
                .build()
        }
        controller.shuffleModeEnabled = shuffle
        controller.setMediaItems(items, startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0L)
        controller.prepare()
        controller.play()
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    fun seekTo(positionMs: Long) {
        mediaController?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun currentPositionMs(): Long = mediaController?.currentPosition?.coerceAtLeast(0L) ?: 0L

    fun durationMs(): Long {
        val d = mediaController?.duration ?: 0L
        return if (d > 0L) d else 0L
    }

    fun currentMediaItem(): MediaItem? = mediaController?.currentMediaItem

    fun isPlaying(): Boolean = mediaController?.isPlaying == true

    fun isShuffleEnabled(): Boolean = mediaController?.shuffleModeEnabled == true

    fun repeatMode(): Int = mediaController?.repeatMode ?: Player.REPEAT_MODE_OFF

    fun toggleShuffle(): Boolean {
        val controller = mediaController ?: return false
        val next = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = next
        return next
    }

    fun cycleRepeatMode(): Int {
        val controller = mediaController ?: return Player.REPEAT_MODE_OFF
        val next = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = next
        return next
    }

    fun next() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        } else if (controller.mediaItemCount > 0) {
            controller.seekTo(0, 0L)
        }
    }

    fun previous() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
        }
    }

    fun addListener(listener: Player.Listener) {
        if (listeners.add(listener)) {
            mediaController?.addListener(listener)
        }
    }

    fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        mediaController?.removeListener(listener)
    }

    fun addOnConnectedListener(callback: () -> Unit) {
        onConnectedCallbacks += callback
        if (mediaController != null) {
            callback()
        }
    }

    fun removeOnConnectedListener(callback: () -> Unit) {
        onConnectedCallbacks.remove(callback)
    }

    fun release() {
        val controller = mediaController
        if (controller != null) {
            listeners.forEach { controller.removeListener(it) }
        }
        listeners.clear()
        onConnectedCallbacks.clear()
        mediaController = null
        MediaController.releaseFuture(controllerFuture)
    }

    data class EqBand(
        val index: Short,
        val centerFreqHz: Int,
        val levelMb: Short,
        val minMb: Short,
        val maxMb: Short
    )
}
