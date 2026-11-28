package ru.mangavoice

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button

/** Общие цвета и фигуры оформления. */
object Ui {
    val BACKGROUND = Color.parseColor("#14122B")
    val SURFACE = Color.parseColor("#262047")
    val ACCENT = Color.parseColor("#FF5C8A")
    val ORANGE = Color.parseColor("#FF9A5C")
    val BLUE = Color.parseColor("#2F7FD1")
    val PINK = Color.parseColor("#D9477A")
    val MUTED = Color.parseColor("#B9B2DD")

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun shape(view: View, vararg colors: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(view.context, 16).toFloat()
        if (colors.size == 1) setColor(colors[0]) else {
            this.colors = colors
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
        }
    }

    /** Скруглённая кнопка с откликом на нажатие. */
    fun style(button: Button, vararg colors: Int) {
        button.isAllCaps = false
        button.setTextColor(Color.WHITE)
        button.stateListAnimator = null
        button.minWidth = 0
        button.minimumWidth = 0
        val pad = dp(button.context, 6)
        button.setPadding(pad, pad, pad, pad)
        button.background = RippleDrawable(
            ColorStateList.valueOf(0x55FFFFFF), shape(button, *colors), null
        )
    }
}
