package com.chmouel.noisetimer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

internal const val FADE_SECONDS = 20

enum class NoiseType { WHITE, PINK, BROWN }

enum class PlaybackStatus { STOPPED, PLAYING, PAUSED }

data class NoisePlayerState(
    val status: PlaybackStatus = PlaybackStatus.STOPPED,
    val noiseType: NoiseType = NoiseType.WHITE,
    val volume: Float = 0.6f,
    val noiseVolume: Float = 1f,
    val guide: SleepGuide = SleepGuide.OFF,
    val durations: GuideDurations = GuideDurations(),
    val voice: VoiceSettings = VoiceSettings(),
    val timerMinutes: Int = 0,
    val fadeOutEnabled: Boolean = true,
    val mediaControlsEnabled: Boolean = true,
    val remainingMillis: Long = timerMinutes * 60_000L,
) {
    val isPlaying get() = status == PlaybackStatus.PLAYING
    internal val noiseGain get() = volume * noiseVolume

    internal fun voiceGain(seconds: Double, preview: VoiceSettings? = null): Float {
        if (preview == null && (!isPlaying || !voice.enabled(guide))) return 0f
        val gain = if (preview == null && guide == SleepGuide.WORD_SHUFFLE) WordShuffle.gain(seconds, durations.shuffle) else 1f
        val fade = fadeGainFor(remainingMillis, FADE_SECONDS, fadeOutEnabled && isPlaying)
        return volume * (preview ?: voice).volume * gain * fade
    }

    fun withTimer(minutes: Int) = copy(timerMinutes = minutes, remainingMillis = minutes * 60_000L)

    fun withStatus(next: PlaybackStatus) = when (next) {
        PlaybackStatus.STOPPED -> copy(status = next, remainingMillis = timerMinutes * 60_000L)
        PlaybackStatus.PAUSED -> if (isPlaying) copy(status = next) else this
        PlaybackStatus.PLAYING -> copy(status = next)
    }
}

/**
 * Singleton real-time noise generator.
 *
 * Samples are synthesized on a dedicated audio thread and streamed straight
 * into an [AudioTrack] in [AudioTrack.MODE_STREAM] - there is no pre-baked
 * loop, so playback is endless and click-free by construction. The engine
 * is independent of any Activity/Service lifecycle: [MainActivity] observes
 * [state] directly, and [NoiseService] publishes the system playback controls.
 */
object NoiseEngine {

    private const val PREFS_NAME = "noise_timer_prefs"
    private const val KEY_NOISE_TYPE = "noise_type"
    private const val KEY_GUIDE = "sleep_guide"
    private const val KEY_VOLUME = "volume"
    private const val KEY_NOISE_VOLUME = "noise_volume"
    private const val KEY_TIMER_MINUTES = "timer_minutes"
    private const val KEY_FADE_OUT = "fade_out"
    private const val KEY_MEDIA_CONTROLS = "media_controls"

    private const val KEY_BREATHING_MINUTES = "breathing_minutes"
    private const val KEY_SHUFFLE_MINUTES = "shuffle_minutes"
    private const val KEY_CUES = "spoken_cues"
    private const val KEY_LANGUAGE = "voice_language"
    private const val KEY_VOICE_VOLUME = "voice_volume"

    private lateinit var voices: VoicePlayer

    private val _state = MutableStateFlow(NoisePlayerState())
    val state: StateFlow<NoisePlayerState> = _state

    private var audioThread: Thread? = null
    @Volatile private var running = false
    private val playbackGenerations = GenerationCounter()
    private val timerGenerations = GenerationCounter()
    private val lock = Any()

    @Volatile private var guideSession = GuideSession(SleepGuide.OFF)
    @Volatile private var fadeGain = 1f
    @Volatile private var noiseType = NoiseType.WHITE

    private var timerJob: Job? = null
    private val engineScope = CoroutineScope(Dispatchers.Default)

    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = prefs()
        val savedType = NoiseType.entries.getOrElse(prefs.getInt(KEY_NOISE_TYPE, 0)) { NoiseType.WHITE }
        val savedVolume = prefs.getFloat(KEY_VOLUME, 0.6f)
        val savedTimer = prefs.getInt(KEY_TIMER_MINUTES, 0)
        val savedFade = prefs.getBoolean(KEY_FADE_OUT, true)
        val savedControls = prefs.getBoolean(KEY_MEDIA_CONTROLS, true)
        val mode = prefs.getString(KEY_GUIDE, null)
        val language = prefs.getString(KEY_LANGUAGE, null)
        val durations = GuideDurations(
            breathing = prefs.getInt(KEY_BREATHING_MINUTES, 5),
            shuffle = prefs.getInt(KEY_SHUFFLE_MINUTES, 15),
        )
        guideSession = GuideSession(SleepGuide.entries.find { it.name == mode } ?: SleepGuide.OFF, durations)
        noiseType = savedType
        _state.update {
            it.withTimer(savedTimer).copy(
                noiseType = savedType,
                volume = savedVolume,
                noiseVolume = prefs.getFloat(KEY_NOISE_VOLUME, 1f),
                guide = guideSession.mode,
                durations = durations,
                voice = VoiceSettings(
                    cues = prefs.getBoolean(KEY_CUES, false),
                    language = VoiceLanguage.entries.find { it.code == language }
                        ?: VoiceLanguage.deviceDefault(),
                    volume = prefs.getFloat(KEY_VOICE_VOLUME, 0.4f),
                ),
                mediaControlsEnabled = savedControls,
                fadeOutEnabled = savedFade,
            )
        }
        val main = CoroutineScope(Dispatchers.Main.immediate)
        voices = VoicePlayer(context.applicationContext.assets, main)
        main.launch {
            state.collect { voices.sync(it, guideSession) }
        }
    }

    private fun prefs() = appContext!!.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun setNoiseType(type: NoiseType) {
        noiseType = type
        _state.update { it.copy(noiseType = type) }
        prefs().edit { putInt(KEY_NOISE_TYPE, type.ordinal) }
    }

    fun previewVoice(settings: VoiceSettings) = voices.preview(settings)

    fun setPreviewVolume(volume: Float) = voices.setPreviewVolume(volume)

    fun stopPreview() = voices.stopPreview()

    fun setGuide(mode: SleepGuide, voice: VoiceSettings, durations: GuideDurations) {
        synchronized(lock) {
            guideSession = guideSession.select(mode, durations)
            _state.update { it.copy(guide = mode, voice = voice, durations = durations) }
        }
        prefs().edit {
            putString(KEY_GUIDE, mode.name)
            putInt(KEY_BREATHING_MINUTES, durations.breathing)
            putInt(KEY_SHUFFLE_MINUTES, durations.shuffle)
            putBoolean(KEY_CUES, voice.cues)
            putString(KEY_LANGUAGE, voice.language.code)
            putFloat(KEY_VOICE_VOLUME, voice.volume)
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        prefs().edit { putFloat(KEY_VOLUME, clamped) }
    }

    fun setNoiseVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(noiseVolume = clamped) }
        prefs().edit { putFloat(KEY_NOISE_VOLUME, clamped) }
    }

    fun setVoiceVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(voice = it.voice.copy(volume = clamped)) }
        prefs().edit { putFloat(KEY_VOICE_VOLUME, clamped) }
    }

    fun setFadeOutEnabled(enabled: Boolean) {
        _state.update { it.copy(fadeOutEnabled = enabled) }
        prefs().edit { putBoolean(KEY_FADE_OUT, enabled) }
    }

    fun setMediaControlsEnabled(enabled: Boolean) {
        _state.update { it.copy(mediaControlsEnabled = enabled) }
        prefs().edit { putBoolean(KEY_MEDIA_CONTROLS, enabled) }
    }

    fun setTimerMinutes(minutes: Int) {
        synchronized(lock) {
            _state.update { it.withTimer(minutes) }
            if (_state.value.isPlaying) restartTimer()
        }
        prefs().edit { putInt(KEY_TIMER_MINUTES, minutes) }
    }

    fun play() {
        synchronized(lock) {
            if (running) return
            running = true
            _state.update { it.withStatus(PlaybackStatus.PLAYING) }
            restartTimer()
            startAudioThread(playbackGenerations.advance())
        }
    }

    fun pause() {
        stopPlayback(paused = true)?.join(500)
    }

    fun stop() {
        stopPlayback()?.join(500)
    }

    private fun restartTimer() {
        timerJob?.cancel()
        val generation = timerGenerations.advance()
        val duration = _state.value.remainingMillis
        fadeGain = fadeGainFor(duration, FADE_SECONDS, _state.value.fadeOutEnabled)
        if (duration <= 0) return

        val endAt = SystemClock.elapsedRealtime() + duration
        timerJob = engineScope.launch {
            while (isActive) {
                synchronized(lock) {
                    if (!timerGenerations.isCurrent(generation)) return@launch
                    val remaining = endAt - SystemClock.elapsedRealtime()
                    if (remaining <= 0) {
                        stopPlayback()
                        return@launch
                    }
                    _state.update { it.copy(remainingMillis = remaining) }
                    fadeGain = fadeGainFor(remaining, FADE_SECONDS, _state.value.fadeOutEnabled)
                }
                delay(200)
            }
        }
    }

    private fun startAudioThread(generation: Int) {
        // All AudioTrack setup (including the native sample-rate/buffer-size
        // queries and AudioTrack.Builder().build()) must happen off the
        // caller's thread. On some devices/emulators these calls can block
        // for several seconds while the audio HAL/policy service connects,
        // and this function is invoked synchronously from the foreground
        // service's onStartCommand() (main thread) right after
        // startForeground() — blocking there risks ANRs and, in the worst
        // case, can delay things enough to trip Android's
        // "did not call startForeground in time" watchdog on a subsequent
        // call. Doing everything inside the background thread keeps the
        // caller non-blocking.
        audioThread = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

            val sampleRate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
                .takeIf { it > 0 } ?: 44100
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).let { if (it > 0) it else 4096 }
            val bufferSize = minBuf * 2

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                stopPlayback(expectedGeneration = generation)
                return@Thread
            }

            if (!playbackGenerations.isCurrent(generation) || !running) {
                track.release()
                return@Thread
            }

            runGeneratorLoop(track, bufferSize, generation)
        }.apply { start() }
    }

    private fun stopPlayback(paused: Boolean = false, expectedGeneration: Int? = null): Thread? {
        return synchronized(lock) {
            if (expectedGeneration != null && !playbackGenerations.isCurrent(expectedGeneration)) return null
            running = false
            playbackGenerations.advance()
            if (!paused) guideSession = GuideSession(guideSession.mode, guideSession.durations)
            timerGenerations.advance()
            timerJob?.cancel()
            timerJob = null
            val thread = audioThread
            audioThread = null
            _state.update { it.withStatus(if (paused) PlaybackStatus.PAUSED else PlaybackStatus.STOPPED) }
            thread
        }
    }

    private fun runGeneratorLoop(track: AudioTrack, bufferSize: Int, generation: Int) {
        val framesPerBuffer = bufferSize / 2
        val shortBuffer = ShortArray(framesPerBuffer)
        val pinkFilter = PinkNoiseFilter()
        // Brown (red) noise running integrator state.
        var brown = 0.0

        if (!playbackGenerations.isCurrent(generation) || !running) {
            track.release()
            return
        }

        val sampleRate = track.sampleRate
        var modulation = guideSession.gain
        var level = _state.value.noiseGain.toDouble()
        var background = backgroundGain(noiseType, _state.value, guideSession.seconds, voices.previewAudible)
        track.play()
        try {
            while (running) {
                // Capture before the generation check so a retiring thread
                // can never advance the replacement session.
                val session = guideSession
                if (!playbackGenerations.isCurrent(generation)) break
                val type = noiseType
                // Interpolate between buffer endpoints. Switching modes also
                // ramps from the current gain instead of stepping mid-stream.
                val target = session.advance(framesPerBuffer, sampleRate)
                val step = ((target - modulation) / framesPerBuffer)
                    .coerceIn(-1.0 / sampleRate, 1.0 / sampleRate)
                val state = _state.value
                val targetLevel = state.noiseGain.toDouble()
                val levelStep = (targetLevel - level) / framesPerBuffer
                val mix = backgroundGain(type, state, session.seconds, voices.previewAudible)
                val mixStep = ((mix - background) / framesPerBuffer)
                    .coerceIn(-8.0 / sampleRate, 0.5 / sampleRate)
                for (i in 0 until framesPerBuffer) {
                    val white = Random.nextDouble(-1.0, 1.0)
                    val sample = when (type) {
                        NoiseType.WHITE -> white
                        NoiseType.PINK -> pinkFilter.next(white)
                        NoiseType.BROWN -> {
                            brown = nextBrownSample(brown, white)
                            brown * 3.5
                        }
                    }
                    modulation += step
                    background += mixStep
                    level += levelStep
                    val gain = level * fadeGain * modulation * background
                    val clamped = (sample * gain).coerceIn(-1.0, 1.0)
                    shortBuffer[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
                }
                level = targetLevel
                val written = track.write(shortBuffer, 0, framesPerBuffer)
                if (written <= 0) {
                    stopPlayback(expectedGeneration = generation)
                    break
                }
            }
        } finally {
            track.stop()
            track.release()
            synchronized(lock) {
                if (audioThread === Thread.currentThread()) {
                    audioThread = null
                }
            }
        }
    }
}
