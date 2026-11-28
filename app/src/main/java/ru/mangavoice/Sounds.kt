package ru.mangavoice

import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool

/** Настройки звука, общие для плеера и диалога. */
class SoundSettings(context: Context) {
    private val prefs = context.getSharedPreferences("sound", Context.MODE_PRIVATE)

    var musicVolume: Int
        get() = prefs.getInt("music", 30)
        set(value) = prefs.edit().putInt("music", value).apply()

    var effects: Boolean
        get() = prefs.getBoolean("effects", true)
        set(value) = prefs.edit().putBoolean("effects", value).apply()
}

/** Короткие эффекты поверх озвучки. */
class EffectPlayer(context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val ids = Effect.values().associateWith {
        val resource = when (it) {
            Effect.EXPLOSION -> R.raw.sfx_explosion
            Effect.HIT -> R.raw.sfx_hit
            Effect.FALL -> R.raw.sfx_fall
            Effect.SLASH -> R.raw.sfx_slash
            Effect.THUNDER -> R.raw.sfx_thunder
            Effect.KNOCK -> R.raw.sfx_knock
            Effect.STEPS -> R.raw.sfx_steps
            Effect.WATER -> R.raw.sfx_water
        }
        pool.load(context, resource, 1)
    }

    fun play(effect: Effect) {
        ids[effect]?.let { pool.play(it, 0.7f, 0.7f, 1, 0, 1f) }
    }

    fun stop() = pool.autoPause()

    fun release() = pool.release()
}

/** Тихая фоновая музыка, встроенная в приложение; под голосом становится ещё тише. */
class BackgroundMusic(private val context: Context, private val settings: SoundSettings) {
    private val tracks = list(context)
    private var player: MediaPlayer? = null
    private var fade: ValueAnimator? = null
    private var index = 0
    private var failures = 0
    private var prepared = false
    private var playing = false
    private var speaking = false
    private var level = 0f

    // даже на максимуме музыка не громче половины, а под речью — ещё втрое тише
    private val target get() = settings.musicVolume / 100f * if (speaking) 0.17f else 0.5f

    fun play() {
        playing = true
        val current = player
        if (current == null) open() else if (prepared) current.start()
    }

    fun pause() {
        playing = false
        if (prepared) player?.pause()
    }

    fun setSpeaking(value: Boolean) {
        speaking = value
        refresh()
    }

    /** Плавно переходит к нужной громкости. */
    fun refresh() {
        fade?.cancel()
        fade = ValueAnimator.ofFloat(level, target).apply {
            duration = 300
            addUpdateListener {
                level = it.animatedValue as Float
                player?.setVolume(level, level)
            }
            start()
        }
    }

    private fun open() {
        if (tracks.isEmpty() || failures >= tracks.size) return
        val next = MediaPlayer()
        player = next
        prepared = false
        try {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            context.assets.openFd(tracks[index % tracks.size]).use {
                next.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            next.setOnPreparedListener {
                prepared = true
                failures = 0
                level = target
                it.setVolume(level, level)
                if (playing) it.start()
            }
            next.setOnCompletionListener { advance() }
            next.setOnErrorListener { _, _, _ -> failures++; advance(); true }
            next.prepareAsync()
        } catch (e: Exception) {
            // файл повреждён
            failures++
            advance()
        }
    }

    private fun advance() {
        player?.release()
        player = null
        prepared = false
        index++
        if (playing) open()
    }

    companion object {
        /** Все треки из папки assets/music. */
        fun list(context: Context): List<String> = context.assets.list("music").orEmpty()
            .filter { it.substringAfterLast('.').lowercase() in setOf("mp3", "ogg", "m4a") }
            .sorted()
            .map { "music/$it" }
    }

    fun release() {
        playing = false
        fade?.cancel()
        player?.release()
        player = null
    }
}
