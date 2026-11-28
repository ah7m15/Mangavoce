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
    private val defaultPitch = floatArrayOf(0.85f, 0.65f, 1.15f, 1.4f)
    private val prefs = activity.getSharedPreferences("voices", Activity.MODE_PRIVATE)

    // Русские голоса, работающие без интернета
    private val system: List<Voice> = runCatching {
        tts.voices.orEmpty().filter {
            it.locale.language == "ru" && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }.sortedBy { it.name }
    }.getOrDefault(emptyList())

    /** Выбирает голос: по полу, а без признаков — чередует мужской и женский. */
    fun choose(gender: Gender?, number: Int): Int = when (gender) {
        Gender.MALE -> number % 2
        Gender.FEMALE -> 2 + number % 2
        null -> if (number % 2 == 0) 0 else 2
    }

    private fun voiceIndex(slot: Int): Int =
        if (system.isEmpty()) 0 else prefs.getInt("voice$slot", slot) % system.size

    private fun pitch(slot: Int) = prefs.getFloat("pitch$slot", defaultPitch[slot])

    fun apply(slot: Int) {
        system.getOrNull(voiceIndex(slot))?.let { tts.voice = it }
        tts.setPitch(pitch(slot))
    }

    fun showSettings() {
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 16, 40, 16)
        }
        list.addView(TextView(activity).apply {
            text = "Русских голосов на телефоне: ${system.size}. " +
                "Подберите для каждой роли голос и высоту."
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
                setOnClickListener {
                    if (system.isNotEmpty()) {
                        prefs.edit().putInt("voice$slot", (voiceIndex(slot) + 1) % system.size).apply()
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
            .setTitle("Голоса")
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
