package ru.mangavoice

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView

/** Заставка с обложкой. Нажатие пропускает её. */
class SplashActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val open = Runnable {
        if (!isFinishing) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(ImageView(this).apply {
            setImageResource(R.drawable.cover)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
            animate().alpha(1f).setDuration(500).start()
            setOnClickListener { handler.removeCallbacks(open); open.run() }
        })
    }

    override fun onStart() {
        super.onStart()
        handler.postDelayed(open, 2000)
    }

    override fun onStop() {
        handler.removeCallbacks(open)
        super.onStop()
    }
}
