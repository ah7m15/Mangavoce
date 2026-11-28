package ru.mangavoice

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import org.json.JSONArray

/** Экран с браузером: открываем главу, прокручиваем и собираем картинки. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var address: EditText
    private var language = RUSSIAN
    private lateinit var hint: View
    private lateinit var create: Button
    private val handler = Handler(Looper.getMainLooper())
    private var startPending = false // начать, как только откроется страница
    private val autoStart = Runnable {
        if (startPending) { startPending = false; collect() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val gap = Ui.dp(this, 8)
        address = EditText(this).apply {
            this.hint = "Ссылка на главу манги"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Ui.MUTED)
            background = Ui.shape(this, Ui.SURFACE)
            setPadding(gap * 2, gap, gap * 2, gap)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> openPage(); true }
        }
        val title = TextView(this).apply {
            text = SpannableString("MangaVoice").apply {
                setSpan(ForegroundColorSpan(Ui.ACCENT), 5, length, 0)
            }
            textSize = 24f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawablesWithIntrinsicBounds(R.mipmap.ic_launcher, 0, 0, 0)
            compoundDrawablePadding = gap
        }

        val chips = listOf("Русский", "Английский", "Японский").map { name ->
            Button(this).apply { text = name }
        }
        val prefs = getSharedPreferences("main", MODE_PRIVATE)
        fun select(index: Int) {
            language = index
            prefs.edit().putInt("language", index).apply()
            chips.forEachIndexed { i, chip -> Ui.style(chip, if (i == index) Ui.ACCENT else Ui.SURFACE) }
        }
        chips.forEachIndexed { i, chip -> chip.setOnClickListener { select(i) } }
        select(prefs.getInt("language", RUSSIAN).coerceIn(chips.indices))

        create = Button(this).apply {
            text = START
            textSize = 17f
            Ui.style(this, Ui.ACCENT, Ui.ORANGE)
            setOnClickListener { start() }
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    address.setText(url)
                    if (startPending) {
                        // ждём, пока закончатся переадресации и загрузятся картинки
                        handler.removeCallbacks(autoStart)
                        handler.postDelayed(autoStart, 2000)
                    }
                }
            }
        }
        // Подсказка, пока страница не открыта
        hint = TextView(this).apply {
            text = "1. Вставьте ссылку на главу\n\n2. Выберите язык манги\n\n3. Нажмите «Начать»"
            textSize = 17f
            setTextColor(Ui.MUTED)
            gravity = Gravity.CENTER
            background = Ui.shape(this, Ui.SURFACE)
            setPadding(gap * 3, gap * 3, gap * 3, gap * 3)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap, gap, gap, gap)
            addView(title)
            addView(LinearLayout(context).apply {
                setPadding(0, gap, 0, gap)
                addView(address, LinearLayout.LayoutParams(0, -1, 1f))
            })
            addView(FrameLayout(context).apply {
                addView(web)
                addView(hint)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(context).apply {
                setPadding(0, gap, 0, gap)
                chips.forEach {
                    addView(it, LinearLayout.LayoutParams(0, Ui.dp(context, 44), 1f).apply {
                        setMargins(gap / 4, 0, gap / 4, 0)
                    })
                }
            })
            addView(create, LinearLayout.LayoutParams(-1, Ui.dp(context, 56)))
        }
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(content)
        })
        // Ссылка, переданная через «Поделиться»
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
            Regex("https?://\\S+").find(shared)?.let { address.setText(it.value); openPage() }
        }
    }

    /** Единая кнопка: открывает ссылку, если нужно, и запускает воспроизведение. */
    private fun start() {
        handler.removeCallbacks(autoStart)
        val typed = address.text.toString().trim()
        if (web.url != null && (typed.isEmpty() || typed == web.url)) {
            startPending = false
            collect()
        } else if (typed.isEmpty()) {
            toast("Вставьте ссылку на главу")
        } else {
            startPending = true
            create.text = "Открываю страницу…"
            openPage()
        }
    }

    private fun openPage() {
        var url = address.text.toString().trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http")) url = "https://$url"
        hint.visibility = View.GONE
        web.loadUrl(url)
    }

    /** Прокручиваем страницу, чтобы догрузились «ленивые» картинки. */
    private fun collect() {
        if (web.url == null) return toast("Сначала откройте страницу")
        create.isEnabled = false
        create.text = "Загружаю страницы…"
        web.evaluateJavascript("window.scrollTo(0,0)", null)
        scrollStep(0)
    }

    private fun scrollStep(step: Int) {
        val js = "(function(){window.scrollBy(0,window.innerHeight);" +
            "return window.innerHeight+window.scrollY>=document.documentElement.scrollHeight-5})()"
        web.evaluateJavascript(js) { atBottom ->
            if (isDestroyed) return@evaluateJavascript
            if (atBottom == "true" || step >= 150) handler.postDelayed({ readImages() }, 1500)
            else handler.postDelayed({ scrollStep(step + 1) }, 300)
        }
    }

    private fun readImages() {
        if (isDestroyed) return
        val js = """
            (function(){
              var out=[];
              document.querySelectorAll('img').forEach(function(i){
                var lazy=i.getAttribute('data-src')||i.getAttribute('data-original')||i.getAttribute('data-lazy-src');
                var s=lazy||i.currentSrc||i.src;
                if(!s) return;
                try{s=new URL(s.trim(),location.href).href}catch(e){return}
                var big=i.naturalWidth>=400&&i.naturalHeight>=300;
                var pending=lazy&&i.naturalWidth<50;
                if((big||pending)&&s.indexOf('http')===0&&out.indexOf(s)<0) out.push(s);
              });
              return out;
            })()
        """
        web.evaluateJavascript(js) { json ->
            create.isEnabled = true
            create.text = START
            val array = runCatching { JSONArray(json) }.getOrNull()
            if (array == null || array.length() == 0) {
                return@evaluateJavascript toast(
                    "Страницы не найдены. Дождитесь загрузки или пройдите проверку на сайте и нажмите «Начать» снова."
                )
            }
            val urls = ArrayList((0 until array.length()).map { array.getString(it) })
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putStringArrayListExtra("urls", urls)
                putExtra("language", language)
                putExtra("referer", web.url)
                putExtra("agent", web.settings.userAgentString)
                putExtra("cookies", CookieManager.getInstance().getCookie(web.url))
            })
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    private companion object {
        const val START = "▶  Начать"
    }
}
