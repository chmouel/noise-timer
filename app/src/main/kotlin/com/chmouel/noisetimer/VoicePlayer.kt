package com.chmouel.noisetimer

import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Confined to the main looper, including all MediaPlayer callbacks. */
internal class VoicePlayer(private val assets: AssetManager, private val scope: CoroutineScope) {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var busy = false
    private var preview: VoiceSettings? = null
    @Volatile var previewMix = false
        private set
    private var session: GuideSession? = null
    private var schedule = VoiceSchedule(SleepGuide.OFF)
    private var job: Job? = null
    private var state = NoisePlayerState()

    fun sync(current: NoisePlayerState, guide: GuideSession) {
        val changed = session !== guide
        val wasPlaying = state.isPlaying
        val resized = guide.mode == SleepGuide.WORD_SHUFFLE && state.durations.shuffle != current.durations.shuffle
        state = current
        if (changed) {
            session = guide
            schedule = VoiceSchedule(guide.mode, shuffleMinutes = current.durations.shuffle)
        } else if (resized) {
            job?.cancel()
            job = null
            schedule.resizeShuffle(current.durations.shuffle, guide.seconds)
        }
        val enabled = state.voice.enabled(guide.mode)
        if (changed || !enabled || !state.isPlaying) {
            job?.cancel()
            job = null
            if (changed || (preview == null && !enabled) || (wasPlaying && !state.isPlaying && preview != null)) {
                release()
            } else if (wasPlaying && !state.isPlaying && prepared) {
                player?.pause()
            }
        }
        updateVolume()
        if (!enabled || !state.isPlaying) return
        if (!wasPlaying && prepared && preview == null) player?.start()
        if (job == null) {
            job = scope.launch {
                while (isActive && schedule.nextAt.isFinite()) {
                    val elapsed = guide.seconds
                    if (elapsed == 0.0 || elapsed < schedule.nextAt) {
                        delay(((schedule.nextAt - elapsed) * 1000).toLong().coerceAtLeast(40))
                        continue
                    }
                    val clip = schedule.next(elapsed)
                    if (clip != null && !busy) play(clip, state.voice.language)
                }
                if (!busy) release()
            }
        }
    }

    fun preview(settings: VoiceSettings) {
        release()
        // Keep the same balance between samples until the sheet closes.
        previewMix = true
        preview = settings
        play("breathing/shoulders", settings.language)
    }

    fun setPreviewVolume(volume: Float) {
        preview = preview?.copy(volume = volume) ?: return
        updateVolume()
    }

    fun stopPreview() {
        previewMix = false
        if (preview != null) release()
    }

    private fun updateVolume() {
        if (!prepared) return
        val level = state.voiceGain(session?.seconds ?: 0.0, preview)
        player?.setVolume(level, level)
    }

    private fun play(clip: String, language: VoiceLanguage) {
        busy = true
        try {
            val mp = player?.apply { reset() } ?: MediaPlayer().also { player = it }
            mp.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            mp.setOnErrorListener { failed, _, _ ->
                if (failed === player) release()
                true
            }
            mp.setOnPreparedListener {
                if (it !== player) return@setOnPreparedListener
                prepared = true
                updateVolume()
                if (preview != null || state.isPlaying) it.start()
            }
            mp.setOnCompletionListener {
                if (it !== player) return@setOnCompletionListener
                busy = false
                prepared = false
                if (preview != null || !schedule.nextAt.isFinite()) release()
            }
            assets.openFd("voices/${language.code}/$clip.ogg").use {
                mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            mp.prepareAsync()
        } catch (_: java.io.IOException) {
            release()
        } catch (_: RuntimeException) {
            release()
        }
    }

    private fun release() {
        player?.release()
        player = null
        preview = null
        busy = false
        prepared = false
    }
}
