package ru.mangavoice

import android.app.Activity
import android.app.AlertDialog
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.widget.*

/** Четыре голоса: 0 и 1 — мужские, 2 и 3 — женские. Настройки сохраняются. */
class VoiceBank(private val activity: Activity, private val tts: TextToSpeech) {
    val names = listOf("М1", "М2", "Ж1", "Ж2")
    private val titles = listOf("Мужской 1", "Мужской 2", "Женский 1", "Женский 2")
    private val defaultPitch = floatArrayOf(0.95f, 0.82f, 1.05f, 1.18f)
    private val prefs = activity.getSharedPreferences("voices", Activity.MODE_PRIVATE)

    private val installed: List<Voice> = runCatching {
        tts.voices.orEmpty().filter {
            it.locale.language == "ru" &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }.sortedBy { it.name }
    }.getOrDefault(emptyList())

    // Онлайн-голос не сработал: до закрытия плеера используем только локальные
    private var networkFailed = false

    private var online: Boolean
        get() = prefs.getBoolean("online", true)
        set(value) = prefs.edit().putBoolean("online", value).apply()

    private val usingOnline
        get() = online && !networkFailed && installed.any { it.isNetworkConnectionRequired }

    /** Онлайн-голоса звучат живее; без них берём те, что есть на телефоне. */
    private val system: List<Voice>
        get() {
            val wanted = usingOnline
            return installed.filter { it.isNetworkConnectionRequired == wanted }
        }

    /** Возвращает true, если стоит повторить реплику локальным голосом. */
    fun fallBack(): Boolean {
        if (!usingOnline) return false
        networkFailed = true
        return true
    }

    /** Выбирает голос: по полу, а без признаков — чередует мужской и женский. */
    fun choose(gender: Gender?, number: Int): Int = when (gender) {
        Gender.MALE -> number % 2
        Gender.FEMALE -> 2 + number % 2
        null -> if (number % 2 == 0) 0 else 2
    }

    private fun voiceKey(slot: Int) = if (usingOnline) "online$slot" else "voice$slot"

    private fun voiceIndex(slot: Int): Int =
        if (system.isEmpty()) 0 else prefs.getInt(voiceKey(slot), slot) % system.size

    fun pitch(slot: Int) = prefs.getFloat("pitch$slot", defaultPitch[slot])

    fun apply(slot: Int) {
        system.getOrNull(voiceIndex(slot))?.let { tts.voice = it }
        tts.setPitch(pitch(slot))
    }

    fun showSettings(sound: SoundSettings) {
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 16, 40, 16)
        }
        list.addView(TextView(activity).apply {
            text = "Доступно русских голосов: ${installed.size}. " +
                "Подберите для каждой роли голос и высоту."
        })
        list.addView(CheckBox(activity).apply {
            text = "Звуковые эффекты"
            isChecked = sound.effects
            setOnCheckedChangeListener { _, checked -> sound.effects = checked }
        })
        list.addView(TextView(activity).apply { text = "Громкость музыки" })
        list.addView(SeekBar(activity).apply {
            max = 100
            progress = sound.musicVolume
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    if (user) sound.musicVolume = value
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        })
        val voiceLabels = mutableListOf<() -> Unit>()
        list.addView(CheckBox(activity).apply {
            text = "Живые онлайн-голоса (нужен интернет)"
            isChecked = online
            setOnCheckedChangeListener { _, checked ->
                online = checked
                networkFailed = false
                voiceLabels.forEach { it() }
            }
        })
        for (slot in names.indices) {
            list.addView(TextView(activity).apply {
                text = titles[slot]
                textSize = 18f
                setPadding(0, 24, 0, 0)
            })
            list.addView(Button(activity).apply {
                fun label() = if (system.isEmpty()) "Системный голос"
                else "Голос ${voiceIndex(slot) + 1} из ${system.size}"
                text = label()
                voiceLabels.add { text = label() }
                setOnClickListener {
                    if (system.isNotEmpty()) {
                        prefs.edit().putInt(voiceKey(slot), (voiceIndex(slot) + 1) % system.size).apply()
                        text = label()
                        test(slot)
                    }
                }
            })
            // высота от 0.5 до 1.8
            list.addView(SeekBar(activity).apply {
                max = 130
                progress = ((pitch(slot) - 0.5f) * 100).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                        if (user) prefs.edit().putFloat("pitch$slot", 0.5f + value / 100f).apply()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) = test(slot)
                })
            })
        }
        AlertDialog.Builder(activity)
            .setTitle("Звук")
            .setView(ScrollView(activity).apply { addView(list) })
            .setPositiveButton("Готово", null)
            .setOnDismissListener { tts.stop() }
            .show()
    }

    private fun test(slot: Int) {
        apply(slot)
        tts.setSpeechRate(1f)
        tts.speak("Привет! Это ${titles[slot].lowercase()} голос.", TextToSpeech.QUEUE_FLUSH, null, "test")
    }
}
