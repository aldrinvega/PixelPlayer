package com.theveloper.pixelplay.data.spoken

import android.content.Context
import androidx.core.content.edit
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.audiobookshelf.AudiobookshelfRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs inside the player service. While an Audiobook or Episode plays it saves Listening
 * progress every few seconds and on every pause, seek, item change and end, and it applies the
 * spoken playback speed (music always plays at normal speed).
 */
@Singleton
class SpokenProgressReporter @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: AudiobookshelfRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("spoken_settings", Context.MODE_PRIVATE)
    private var tickJob: Job? = null

    private val _speed = MutableStateFlow(prefs.getFloat(KEY_SPEED, 1f))
    /** Playback speed for Audiobooks and Episodes. */
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private var player: Player? = null

    fun attach(player: Player) {
        this.player = player
    }

    fun setSpeed(value: Float) {
        val v = value.coerceIn(0.5f, 3f)
        _speed.value = v
        prefs.edit { putFloat(KEY_SPEED, v) }
        val p = player ?: return
        if (SpokenRef.isSpoken(p.currentMediaItem?.mediaId)) p.setPlaybackSpeed(v)
    }

    private var lastMediaId: String? = null

    fun onMediaItemTransition(player: Player) {
        this.player = player
        val current = SpokenRef.parse(player.currentMediaItem?.mediaId)
        val prevRef = SpokenRef.parse(lastMediaId)
        lastMediaId = player.currentMediaItem?.mediaId
        // Moving to the next file of the same multi-file book: its start is the new position.
        if (current != null && prevRef != null && prevRef.itemId == current.itemId && prevRef.episodeId == current.episodeId) {
            save(current, current.startOffsetMs, finished = false)
        }
        val wanted = if (current != null) _speed.value else 1f
        if (player.playbackParameters.speed != wanted) player.setPlaybackSpeed(wanted)
        if (current != null && player.isPlaying) startTicking(player) else if (current == null) stopTicking()
    }

    fun onIsPlayingChanged(player: Player, isPlaying: Boolean) {
        this.player = player
        if (!SpokenRef.isSpoken(player.currentMediaItem?.mediaId)) {
            stopTicking()
            return
        }
        report(player)
        if (isPlaying) startTicking(player) else stopTicking()
    }

    fun onSeek(player: Player) {
        if (SpokenRef.isSpoken(player.currentMediaItem?.mediaId)) report(player)
    }

    /** Playback reached the end of the queue. Marks the Audiobook or Episode finished. */
    fun onEnded(player: Player) {
        stopTicking()
        val ref = SpokenRef.parse(player.currentMediaItem?.mediaId) ?: return
        val isLastFile = !player.hasNextMediaItem() ||
            SpokenRef.parse(runCatching { player.getMediaItemAt(player.nextMediaItemIndex).mediaId }.getOrNull())?.itemId != ref.itemId
        if (isLastFile) save(ref, ref.totalMs, finished = true)
    }

    fun report(player: Player) {
        val ref = SpokenRef.parse(player.currentMediaItem?.mediaId) ?: return
        val global = ref.startOffsetMs + player.currentPosition.coerceAtLeast(0L)
        save(ref, global, finished = false)
    }

    private fun save(ref: SpokenRef, globalMs: Long, finished: Boolean) {
        val total = ref.totalMs.coerceAtLeast(globalMs)
        repository.saveProgress(
            itemId = ref.itemId,
            episodeId = ref.episodeId,
            currentTimeSec = globalMs / 1000.0,
            durationSec = total / 1000.0,
            finished = finished
        )
    }

    private fun startTicking(player: Player) {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                if (player.isPlaying) report(player)
            }
        }
    }

    private fun stopTicking() {
        tickJob?.cancel()
        tickJob = null
    }

    companion object {
        private const val KEY_SPEED = "speed"
        private const val TICK_MS = 15_000L
        val SPEEDS = listOf(0.8f, 1f, 1.2f, 1.5f, 1.75f, 2f)
    }
}
