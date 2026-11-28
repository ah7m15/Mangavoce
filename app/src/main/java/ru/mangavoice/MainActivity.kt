package ru.mangavoice

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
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
    private lateinit var language: Spinner
    private lateinit var create: Button
    private val handler = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        address = EditText(this).apply {
            hint = "Ссылка на главу манги"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val open = Button(this).apply { text = "Открыть"; setOnClickListener { openPage() } }
        language = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Русский", "Английский", "Японский")
            )
        }
        create = Button(this).apply { text = "Смотреть с озвучкой"; setOnClickListener { collect() } }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { address.setText(url) }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(LinearLayout(context).apply {
                addView(address, LinearLayout.LayoutParams(0, -2, 1f))
                addView(open)
            })
            addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(language)
            addView(create)
        })
        // Ссылка, переданная через «Поделиться»
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
            Regex("https?://\\S+").find(shared)?.let { address.setText(it.value); openPage() }
        }
    }

    private fun openPage() {
        var url = address.text.toString().trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http")) url = "https://$url"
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
            create.text = "Смотреть с озвучкой"
            val array = runCatching { JSONArray(json) }.getOrNull()
            if (array == null || array.length() == 0) {
                return@evaluateJavascript toast("Страницы манги не найдены. Сайт может не поддерживаться.")
            }
            val urls = ArrayList((0 until array.length()).map { array.getString(it) })
            startActivity(Intent(this, PlayerActivity::class.java).apply {
                putStringArrayListExtra("urls", urls)
                putExtra("language", language.selectedItemPosition)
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
}
