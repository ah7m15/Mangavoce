package ru.mangavoice

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** То, что подготовительный поток передаёт проигрывателю. */
private sealed class Item {
    class Page(val bitmap: Bitmap, val lines: List<Line>, val label: String) : Item()
    class Message(val text: String) : Item()
    class End(val text: String) : Item()
}

/** Проигрывает главу: страница → реплики → камера и голос. */
class PlayerActivity : Activity() {
    private lateinit var scene: SceneView
    private lateinit var subtitle: TextView
    private lateinit var pauseButton: Button
    private lateinit var speedButton: Button
    private lateinit var voice: TextToSpeech
    private var bank: VoiceBank? = null
    private lateinit var sound: SoundSettings
    private lateinit var effects: EffectPlayer
    private lateinit var music: BackgroundMusic
    private var producer: Thread? = null
    private var player: Thread? = null

    // Следующие части готовятся заранее, чтобы не ждать на высокой скорости
    private val queue = ArrayBlockingQueue<Item>(2)
    private val speeds = floatArrayOf(1f, 1.5f, 2f, 3f, 4f, 5f)
    @Volatile private var speedIndex = 0
    private val speed get() = speeds[speedIndex]

    @Volatile private var paused = false
    @Volatile private var skip = false
    @Volatile private var replay = false
    @Volatile private var done = CountDownLatch(0)
    @Volatile private var currentId = ""
    private var utterance = 0
    @Volatile private var failed = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getSharedPreferences("player", MODE_PRIVATE)
        speedIndex = prefs.getInt("speed", 0).coerceIn(speeds.indices)

        sound = SoundSettings(this)
        effects = EffectPlayer(this)
        music = BackgroundMusic(this, sound)
        volumeControlStream = AudioManager.STREAM_MUSIC

        scene = SceneView(this).also { it.speed = speed }
        subtitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 24)
            background = Ui.shape(this, Ui.SURFACE)
            text = "Подготовка… При первом запуске скачиваются языковые модели."
        }
        pauseButton = button("Пауза") { setPaused(!paused) }
        speedButton = button(speedLabel()) {
            speedIndex = (speedIndex + 1) % speeds.size
            prefs.edit().putInt("speed", speedIndex).apply()
            speedButton.text = speedLabel()
            scene.speed = speed
            restartLine()
        }
        val next = button("Пропуск") { skip = true; interruptSpeech() }
        val settings = button("Звук") {
            bank?.let { setPaused(true); it.showSettings(sound) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Ui.BACKGROUND)
            addView(scene, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply {
                val edge = Ui.dp(this@PlayerActivity, 8)
                setMargins(edge, edge, edge, edge / 2)
            })
            addView(row(listOf(pauseButton, speedButton, next, settings)))
            if (BackgroundMusic.list(context).isNotEmpty()) addView(TextView(context).apply {
                text = "Music by Karl Casey @ White Bat Audio"
                textSize = 11f
                setTextColor(Ui.MUTED)
                gravity = Gravity.CENTER
            })
        })

        voice = TextToSpeech(this) { status ->
            if (isDestroyed) return@TextToSpeech
            val ready = status == TextToSpeech.SUCCESS &&
                voice.setLanguage(Locale("ru", "RU")) >= TextToSpeech.LANG_AVAILABLE
            if (!ready) {
                subtitle.text = "Установите русский голос: Настройки → Синтез речи"
                return@TextToSpeech
            }
            voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) {}
                override fun onDone(id: String) = finished(id)
                @Deprecated("Deprecated in Java")
                override fun onError(id: String) {
                    if (id.startsWith("$currentId:") || id == currentId) {
                        failed = true
                        done.countDown()
                    }
                }
                override fun onStop(id: String, interrupted: Boolean) = finished(id)
            })
            bank = VoiceBank(this, voice)
            if (!paused) music.play()
            producer = thread { prepare(queue) }
            player = thread { play() }
        }
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        Ui.style(this, Ui.SURFACE)
        setOnClickListener { action() }
    }

    private fun row(buttons: List<Button>) = LinearLayout(this).apply {
        val edge = Ui.dp(context, 4)
        setPadding(edge, 0, edge, 0)
        buttons.forEach {
            addView(it, LinearLayout.LayoutParams(0, Ui.dp(context, 48), 1f).apply {
                setMargins(edge, edge, edge, edge)
            })
        }
    }

    private fun speedLabel() = "x" + speed.toString().removeSuffix(".0")

    private fun finished(id: String) {
        if (id == currentId) done.countDown()
    }

    private fun interruptSpeech() {
        voice.stop()
        done.countDown()
    }

    /** Повторяет текущую реплику с новыми настройками. */
    private fun restartLine() {
        replay = true
        interruptSpeech()
    }

    /** Фоновый поток: скачивает, распознаёт и переводит. */
    private fun prepare(out: BlockingQueue<Item>) {
        val urls = intent.getStringArrayListExtra("urls") ?: return
        val loader = PageLoader(
            intent.getStringExtra("referer"),
            intent.getStringExtra("agent"),
            intent.getStringExtra("cookies")
        )
        try {
            TextReader(applicationContext, intent.getIntExtra("language", RUSSIAN)).use { reader ->
                reader.prepare()
                var ready = 0
                for ((index, url) in urls.withIndex()) {
                    val label = "Страница ${index + 1} из ${urls.size}"
                    try {
                        for (bitmap in loader.slices(loader.download(url))) {
                            out.put(Item.Page(bitmap, reader.read(bitmap), label))
                            ready++
                        }
                    } catch (e: InterruptedException) {
                        throw e
                    } catch (e: Exception) {
                        out.put(Item.Message("$label пропущена: ${e.message}"))
                    }
                }
                out.put(Item.End(if (ready > 0) "Конец главы" else "Не удалось загрузить ни одной страницы"))
            }
        } catch (e: InterruptedException) {
            // экран закрыт
        } catch (e: Exception) {
            try {
                out.put(Item.End("Ошибка: ${e.message}. Проверьте интернет."))
            } catch (closed: InterruptedException) {
                // экран закрыт
            }
        }
    }

    private fun play() {
        var number = 0
        try {
            while (true) {
                when (val item = queue.take()) {
                    is Item.End -> {
                        show(item.text)
                        ui { music.pause() }
                        return
                    }
                    is Item.Message -> {
                        show(item.text)
                        rest(1500)
                    }
                    is Item.Page -> {
                        skip = false
                        ui { scene.showPage(item.bitmap); subtitle.text = item.label }
                        rest(800)
                        if (item.lines.isEmpty()) {
                            ui { scene.drift() }
                            rest(2500)
                        }
                        for (line in item.lines) {
                            if (skip) break
                            speak(line, number++)
                        }
                    }
                }
            }
        } catch (e: InterruptedException) {
            // экран закрыт
        }
    }

    /** Ожидание, которое сокращается с ростом скорости и замирает на паузе. */
    private fun rest(millis: Long) {
        var left = millis
        while (left > 0 && !skip) {
            Thread.sleep(50)
            if (!paused) left -= (50 * speed).toLong()
        }
    }

    /** Озвучивает реплику; после паузы или смены настроек повторяет её. */
    private fun speak(line: Line, number: Int) {
        if (line.effect != null) return playEffect(line, line.effect)
        do {
            while (paused) Thread.sleep(100)
            if (skip) return
            replay = false
            failed = false
            done = CountDownLatch(1)
            val latch = done
            ui {
                val voices = bank
                if (paused || skip || voices == null) {
                    latch.countDown()
                } else {
                    val slot = voices.choose(line.gender, number)
                    scene.focus(line.box)
                    subtitle.text = line.text
                    music.setSpeaking(true)
                    voices.apply(slot)
                    currentId = "line${++utterance}"
                    if (!say(line.text, voices.pitch(slot))) latch.countDown()
                }
            }
            latch.await(60, TimeUnit.SECONDS)
            ui { music.setSpeaking(false) }
            // нет связи с онлайн-голосом — повторяем локальным
            if (failed && bank?.fallBack() == true) replay = true
            // небольшая пауза между репликами
            if (!replay) rest(500)
        } while (paused || replay)
    }

    private fun playEffect(line: Line, effect: Effect) {
        while (paused) Thread.sleep(100)
        if (skip) return
        ui {
            scene.focus(line.box)
            subtitle.text = "* ${line.text} *"
            if (sound.effects && !paused) effects.play(effect)
        }
        // эффект звучит с обычной скоростью, поэтому ждём не меньше его начала
        Thread.sleep(maxOf((1400 / speed).toLong(), 600L))
    }

    /** Читает реплику по предложениям, с паузами и интонацией. */
    private fun say(text: String, basePitch: Float): Boolean {
        val phrases = SpeechText.phrases(text)
        if (phrases.isEmpty()) return false
        for ((index, phrase) in phrases.withIndex()) {
            // завершение реплики отмечает только последний фрагмент
            val id = if (index == phrases.lastIndex) currentId else "$currentId:$index"
            voice.setPitch(basePitch * phrase.pitch)
            voice.setSpeechRate(speed * phrase.rate)
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (voice.speak(phrase.text, mode, null, id) != TextToSpeech.SUCCESS) {
                failed = true
                return false
            }
            if (index != phrases.lastIndex) {
                voice.playSilentUtterance(
                    (phrase.pause / speed).toLong(), TextToSpeech.QUEUE_ADD, "$currentId:pause"
                )
            }
        }
        return true
    }

    private fun setPaused(value: Boolean) {
        paused = value
        pauseButton.text = if (value) "Играть" else "Пауза"
        if (value) {
            interruptSpeech()
            effects.stop()
            music.pause()
        } else if (bank != null) {
            music.refresh()
            music.play()
        }
    }

    private fun ui(action: () -> Unit) = runOnUiThread { if (!isDestroyed) action() }

    private fun show(message: String) = ui { subtitle.text = message }

    override fun onStop() {
        super.onStop()
        setPaused(true)
    }

    override fun onDestroy() {
        producer?.interrupt()
        player?.interrupt()
        voice.shutdown()
        effects.release()
        music.release()
        super.onDestroy()
    }
}
