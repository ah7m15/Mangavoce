package ru.mangavoice

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import kotlin.concurrent.thread

/** То, что подготовительный поток передаёт проигрывателю. */
private sealed class Item {
    class Page(val id: Int, val bitmap: Bitmap, val empty: Boolean, val label: String) : Item()
    class Speech(val page: Int, val line: Line, val slot: Int, val sid: Int, val samples: FloatArray) : Item()
    class Message(val text: String) : Item()
    class End(val text: String) : Item()
}

/** Проигрывает главу: страница → реплики → камера и голос. */
class PlayerActivity : Activity() {
    private lateinit var scene: SceneView
    private lateinit var subtitle: TextView
    private lateinit var pauseButton: Button
    private lateinit var speedButton: Button
    @Volatile private var voice: NeuralVoice? = null
    @Volatile private var bank: VoiceBank? = null
    @Volatile private var closed = false
    @Volatile private var skippedPage = 0
    @Volatile private var currentPage = 0
    private lateinit var sound: SoundSettings
    private lateinit var effects: EffectPlayer
    private lateinit var music: BackgroundMusic
    private var producer: Thread? = null
    private var player: Thread? = null

    // Следующие части готовятся заранее, чтобы не ждать на высокой скорости
    private val queue = ArrayBlockingQueue<Item>(4)
    private val speeds = floatArrayOf(1f, 1.5f, 2f, 3f, 4f, 5f)
    @Volatile private var speedIndex = 0
    private val speed get() = speeds[speedIndex]

    @Volatile private var paused = false
    @Volatile private var skip = false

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
            text = "Загружаю голоса… При первом запуске это дольше обычного."
        }
        pauseButton = button("Пауза") { setPaused(!paused) }
        speedButton = button(speedLabel()) {
            speedIndex = (speedIndex + 1) % speeds.size
            prefs.edit().putInt("speed", speedIndex).apply()
            speedButton.text = speedLabel()
            scene.speed = speed
        }
        val next = button("Пропуск") { skip = true; skippedPage = currentPage }
        val settings = button("Звук") {
            val voices = bank
            if (voices == null) toast("Голоса ещё загружаются")
            else { setPaused(true); voices.showSettings(sound) }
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

        producer = thread { prepare(queue) }
        player = thread { play() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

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

    /** Фоновый поток: загружает голоса, скачивает, распознаёт, переводит и озвучивает. */
    private fun prepare(out: BlockingQueue<Item>) {
        val urls = intent.getStringArrayListExtra("urls") ?: return
        val loader = PageLoader(
            intent.getStringExtra("referer"),
            intent.getStringExtra("agent"),
            intent.getStringExtra("cookies")
        )
        try {
            val neural = NeuralVoice(assets)
            synchronized(queue) {
                if (closed) return neural.release()
                voice = neural
            }
            val voices = VoiceBank(this, neural)
            bank = voices
            ui { if (!paused) music.play() }
            show("Распознаю текст… При первом запуске скачиваются языковые модели.")
            var number = 0
            TextReader(applicationContext, intent.getIntExtra("language", RUSSIAN)).use { reader ->
                reader.prepare()
                var ready = 0
                for ((index, url) in urls.withIndex()) {
                    val label = "Страница ${index + 1} из ${urls.size}"
                    try {
                        for (bitmap in loader.slices(loader.download(url))) {
                            val lines = reader.read(bitmap)
                            val page = ++ready
                            out.put(Item.Page(page, bitmap, lines.isEmpty(), label))
                            // реплики озвучиваются по одной, пока играют предыдущие
                            for (line in lines) {
                                if (page <= skippedPage) break
                                val slot = voices.choose(line.gender, number++)
                                val sid = voices.sid(slot)
                                val samples = if (line.effect != null) FloatArray(0)
                                else neural.synthesize(line.text, sid)
                                out.put(Item.Speech(page, line, slot, sid, samples))
                            }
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
        } catch (e: Throwable) {
            // в том числе нехватка памяти или неподдерживаемый процессор
            try {
                out.put(Item.End("Ошибка: ${e.message}"))
            } catch (closed: InterruptedException) {
                // экран закрыт
            }
        }
    }

    private fun play() {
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
                        skip = false
                        rest(1500)
                    }
                    is Item.Page -> {
                        while (paused) Thread.sleep(100)
                        currentPage = item.id
                        skip = false
                        ui { scene.showPage(item.bitmap); subtitle.text = item.label }
                        rest(800)
                        if (item.empty) {
                            ui { scene.drift() }
                            rest(2500)
                        }
                    }
                    is Item.Speech -> if (item.page > skippedPage) {
                        if (item.line.effect != null) playEffect(item.line, item.line.effect)
                        else speak(item)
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

    /** Озвучивает реплику; после паузы повторяет её сначала. */
    private fun speak(item: Item.Speech) {
        val neural = voice ?: return
        val voices = bank ?: return
        var sid = item.sid
        var samples = item.samples
        do {
            while (paused) Thread.sleep(100)
            if (skip) return
            // голос могли сменить в настройках, пока реплика ждала очереди
            if (voices.sid(item.slot) != sid) {
                sid = voices.sid(item.slot)
                samples = neural.synthesize(item.line.text, sid)
            }
            ui {
                scene.focus(item.line.box)
                subtitle.text = item.line.text
                music.setSpeaking(true)
            }
            neural.play(samples, { speed }, { paused || skip || closed })
            ui { music.setSpeaking(false) }
            // небольшая пауза между репликами
            rest(500)
        } while (paused)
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

    private fun setPaused(value: Boolean) {
        paused = value
        pauseButton.text = if (value) "Играть" else "Пауза"
        if (value) {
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
        val neural = synchronized(queue) { closed = true; voice }
        producer?.interrupt()
        player?.interrupt()
        // освобождение ждёт окончания синтеза, поэтому не в главном потоке
        thread { neural?.release() }
        effects.release()
        music.release()
        super.onDestroy()
    }
}
