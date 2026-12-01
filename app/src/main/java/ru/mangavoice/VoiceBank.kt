package ru.mangavoice

import android.app.Activity
import android.app.AlertDialog
import android.widget.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Четыре роли: 0 и 1 — мужские, 2 и 3 — женские. Выбор голосов сохраняется. */
class VoiceBank(private val activity: Activity, private val voice: NeuralVoice) {
    private val titles = listOf("Мужской 1", "Мужской 2", "Женский 1", "Женский 2")
    private val prefs = activity.getSharedPreferences("neural", Activity.MODE_PRIVATE)
    private val testNumber = AtomicInteger()

    /** Выбирает роль: по полу, а без признаков — чередует мужскую и женскую. */
    fun choose(gender: Gender?, number: Int): Int = when (gender) {
        Gender.MALE -> number % 2
        Gender.FEMALE -> 2 + number % 2
        null -> if (number % 2 == 0) 0 else 2
    }

    // в модели женские голоса идут первыми (0–4), мужские — следом (5–9)
    private fun variant(slot: Int) = prefs.getInt("variant$slot", slot % 2)

    fun sid(slot: Int) = variant(slot) + if (slot < 2) 5 else 0

    fun showSettings(sound: SoundSettings) {
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 16, 40, 16)
        }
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
        list.addView(TextView(activity).apply {
            text = "Голоса (нажмите, чтобы сменить и прослушать)"
            setPadding(0, 24, 0, 8)
        })
        for (slot in titles.indices) {
            list.addView(Button(activity).apply {
                fun label() = "${titles[slot]}: вариант ${variant(slot) + 1} из 5"
                text = label()
                isAllCaps = false
                setOnClickListener {
                    prefs.edit().putInt("variant$slot", (variant(slot) + 1) % 5).apply()
                    text = label()
                    test(slot)
                }
            })
        }
        AlertDialog.Builder(activity)
            .setTitle("Звук")
            .setView(ScrollView(activity).apply { addView(list) })
            .setPositiveButton("Готово", null)
            .setOnDismissListener { testNumber.incrementAndGet() }
            .show()
    }

    private fun test(slot: Int) {
        val number = testNumber.incrementAndGet()
        val sid = sid(slot)
        thread {
            val samples = voice.synthesize("Привет! Теперь я буду озвучивать твою мангу.", sid)
            voice.play(samples, { 1f }, { testNumber.get() != number })
        }
    }
}
