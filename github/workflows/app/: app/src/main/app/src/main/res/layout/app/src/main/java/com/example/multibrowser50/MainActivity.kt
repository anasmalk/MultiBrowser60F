package com.example.multibrowser50

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.net.URLEncoder
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: EditText
    private lateinit var btnOpen: Button
    private lateinit var btnCloseAll: Button
    private lateinit var btnCancel: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var container: LinearLayout
    private lateinit var scrollView: ScrollView

    private val handler = Handler(Looper.getMainLooper())
    private val activeWebViews = mutableListOf<WebView>()
    private val stateMap = mutableMapOf<WebView, WindowState>()
    private var isCancelled = false
    private var isLoading = false
    private var userInput = ""

    private val TOTAL_WINDOWS = 50

    // Liste de 8 User-Agents mobiles réalistes
    private val userAgents = listOf(
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 12; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 11; Redmi Note 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/118.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 14; OnePlus 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/121.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 10; Moto G Power) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/117.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 13; SM-S911B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/23.0 Chrome/115.0.0.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Android 13; Mobile; rv:109.0) Gecko/115.0 Firefox/115.0",
        "Mozilla/5.0 (Linux; Android 12; Xiaomi 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    )

    // Script JavaScript pour accepter les cookies et cliquer sur le premier résultat
    private val autoAcceptJs = """
        (function() {
          try {
            var buttons = document.querySelectorAll('button, a[role="button"], div[role="button"], input[type="submit"]');
            var acceptTexts = ['tout accepter', 'j\'accepte', 'accepter tout', 'accept all',
                               'accepter', 'ok', 'continuer', 'd\'accord', 'agree'];
            for (var i = 0; i < buttons.length; i++) {
              var txt = (buttons[i].innerText || buttons[i].textContent || '').toLowerCase().trim();
              for (var j = 0; j < acceptTexts.length; j++) {
                if (txt.indexOf(acceptTexts[j]) !== -1) {
                  buttons[i].click();
                  return 'consent_clicked';
                }
              }
            }
            var selectors = ['div#search a h3', 'div.g a h3', 'div#rso a h3',
                             'div.g a', 'a[jsname]', 'div[data-hveid] a'];
            for (var s = 0; s < selectors.length; s++) {
              var el = document.querySelector(selectors[s]);
              if (el) {
                var link = el.closest('a') || el;
                var href = link.href || '';
                if (href.indexOf('http') === 0 &&
                    href.indexOf('google.com') === -1 &&
                    href.indexOf('google.fr') === -1) {
                  window.location.href = href;
                  return 'result_clicked';
                }
              }
            }
            var isCaptcha = document.querySelector('form#captcha-form') ||
                            document.querySelector('iframe[src*="recaptcha"]') ||
                            document.body.innerText.toLowerCase().indexOf('unusual traffic') !== -1 ||
                            document.body.innerText.toLowerCase().indexOf('trafic exceptionnel') !== -1 ||
                            document.body.innerText.toLowerCase().indexOf('not a robot') !== -1;
            if (isCaptcha) return 'captcha';
            return 'nothing';
          } catch(e) {
            return 'error';
          }
        })();
    """.trimIndent()

    // État de chaque fenêtre
    data class WindowState(
        var state: String = "init",
        var attempts: Int = 0,
        var jsInjections: Int = 0,
        var targetUrl: String = "",
        var currentUrl: String = "",
        var isFinished: Boolean = false,
        var captchaRetries: Int = 0
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        btnOpen = findViewById(R.id.btnOpen)
        btnCloseAll = findViewById(R.id.btnCloseAll)
        btnCancel = findViewById(R.id.btnCancel)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)
        container = findViewById(R.id.container)
        scrollView = findViewById(R.id.scrollView)

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            Log.e("MultiBrowser50", "Exception non gérée", e)
        }

        btnOpen.setOnClickListener { startOpeningWindows() }
        btnCloseAll.setOnClickListener { closeAllWindows() }
        btnCancel.setOnClickListener { cancelLoading() }
    }

    private fun startOpeningWindows() {
        val input = urlInput.text.toString().trim()
        if (input.isEmpty()) {
            Toast.makeText(this, "Veuillez entrer une adresse ou un mot-clé", Toast.LENGTH_SHORT).show()
            return
        }
        if (isLoading) return

        closeAllWindows()
        isLoading = true
        isCancelled = false
        userInput = input

        btnOpen.isEnabled = false
        btnCancel.visibility = View.VISIBLE
        progressBar.visibility = View.VISIBLE
        progressBar.progress = 0

        val searchUrl = buildSearchUrl(input)
        openNextWindow(searchUrl, 0)
    }

    private fun buildSearchUrl(input: String): String {
        if (input.contains(".")) {
            return if (input.startsWith("http://") || input.startsWith("https://")) {
                input
            } else {
                "https://$input"
            }
        }
        val encoded = URLEncoder.encode(input, "UTF-8")
        return "https://www.google.com/search?q=$encoded"
    }

    private fun openNextWindow(searchUrl: String, index: Int) {
        if (isCancelled || index >= TOTAL_WINDOWS) {
            isLoading = false
            runOnUiThread {
                progressBar.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnOpen.isEnabled = true
                if (!isCancelled) {
                    Toast.makeText(this, "50 fenêtres ouvertes", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }

        val webView = createWebView(index, searchUrl)
        runOnUiThread {
            container.addView(webView)
            activeWebViews.add(webView)
            progressBar.progress = index + 1
            tvStatus.text = "Chargement : ${index + 1}/$TOTAL_WINDOWS"
        }

        val delay = 2000L + Random.nextLong(0, 1000)
        handler.postDelayed({
            openNextWindow(searchUrl, index + 1)
        }, delay)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(index: Int, searchUrl: String): WebView {
        val webView = WebView(this)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dpToPx(300)
        )
        params.setMargins(0, 0, 0, dpToPx(8))
        webView.layoutParams = params
        webView.tag = index

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.safeBrowsingEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true

        settings.userAgentString = userAgents[Random.nextInt(userAgents.size)]

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        CookieManager.getInstance().removeAllCookies(null)

        val state = WindowState(targetUrl = searchUrl, currentUrl = searchUrl)
        stateMap[webView] = state

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                val st = stateMap[view] ?: return
                st.currentUrl = url

                if (st.state == "target" || st.isFinished) return

                if (st.jsInjections >= 5) {
                    activateFallback(view, st)
                    return
                }

                st.jsInjections++

                val delay = 1500L + Random.nextLong(0, 1000)
                handler.postDelayed({
                    if (view.isDestroyed) return@postDelayed
                    injectAutoAccept(view, st)
                }, delay)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) {
                    val st = stateMap[view] ?: return
                    st.state = "error"
                    val html = """
                        <html><body style='text-align:center;padding:40px;font-family:sans-serif'>
                        <h3>Impossible de charger cette page</h3>
                        <p style='color:#888'>${error.description}</p>
                        </body></html>
                    """.trimIndent()
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            }
        }

        webView.loadUrl(searchUrl)
        return webView
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun injectAutoAccept(webView: WebView, state: WindowState) {
        if (state.isFinished || webView.isDestroyed) return

        webView.evaluateJavascript(autoAcceptJs) { result ->
            val raw = result?.replace("\"", "")?.trim() ?: "nothing"
            Log.d("MultiBrowser50", "Résultat JS: $raw (injection #${state.jsInjections})")

            when {
                raw.contains("consent_clicked") -> {
                    state.state = "consent"
                    val delay = 1800L + Random.nextLong(0, 700)
                    handler.postDelayed({
                        if (!webView.isDestroyed) {
                            injectAutoAccept(webView, state)
                        }
                    }, delay)
                }

                raw.contains("result_clicked") -> {
                    state.state = "results"
                }

                raw.contains("captcha") -> {
                    state.state = "captcha"
                    state.captchaRetries++
                    if (state.captchaRetries >= 3) {
                        activateFallback(webView, state)
                    } else {
                        webView.settings.userAgentString =
                            userAgents[Random.nextInt(userAgents.size)]
                        val delay = 3000L + Random.nextLong(0, 2000)
                        handler.postDelayed({
                            if (!webView.isDestroyed) {
                                CookieManager.getInstance().removeAllCookies(null)
                                webView.loadUrl(state.targetUrl)
                            }
                        }, delay)
                    }
                }

                raw.contains("nothing") -> {
                    val delay = 2000L + Random.nextLong(0, 1000)
                    handler.postDelayed({
                        if (!webView.isDestroyed && state.jsInjections < 5) {
                            state.jsInjections++
                            injectAutoAccept(webView, state)
                        } else if (state.jsInjections >= 5) {
                            activateFallback(webView, state)
                        }
                    }, delay)
                }

                else -> {
                    if (state.jsInjections >= 5) {
                        activateFallback(webView, state)
                    }
                }
            }
        }
    }

    private fun activateFallback(webView: WebView, state: WindowState) {
        if (state.isFinished) return
        state.isFinished = true
        state.state = "fallback"

        CookieManager.getInstance().removeAllCookies(null)

        val input = userInput.trim()

        if (input.contains(".")) {
            val directUrl = if (input.startsWith("http://") || input.startsWith("https://")) {
                input
            } else {
                "https://$input"
            }
            Log.d("MultiBrowser50", "Fallback direct: $directUrl")
            webView.loadUrl(directUrl)
        } else {
            val fallbackUrl = "https://www.google.com/search?q=" +
                    URLEncoder.encode(input, "UTF-8")
            webView.loadUrl(fallbackUrl)
        }

        handler.postDelayed({
            CookieManager.getInstance().removeAllCookies(null)
        }, 3000)
    }

    private fun cancelLoading() {
        isCancelled = true
        isLoading = false
        handler.removeCallbacksAndMessages(null)
        runOnUiThread {
            btnCancel.visibility = View.GONE
            progressBar.visibility = View.GONE
            btnOpen.isEnabled = true
            Toast.makeText(this, "Chargement annulé", Toast.LENGTH_SHORT).show()
        }
        closeAllWindows()
    }

    private fun closeAllWindows() {
        handler.removeCallbacksAndMessages(null)
        isCancelled = true
        isLoading = false

        runOnUiThread {
            for (wv in activeWebViews) {
                try {
                    wv.stopLoading()
                    wv.destroy()
                } catch (e: Exception) {
                    Log.e("MultiBrowser50", "Erreur destruction WebView", e)
                }
            }
            activeWebViews.clear()
            stateMap.clear()
            container.removeAllViews()

            progressBar.visibility = View.GONE
            btnCancel.visibility = View.GONE
            btnOpen.isEnabled = true
            tvStatus.text = "Fenêtres ouvertes : 0"
            Toast.makeText(this, "Toutes les fenêtres sont fermées", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        for (wv in activeWebViews) {
            try {
                wv.destroy()
            } catch (e: Exception) { /* ignorer */ }
        }
    }
}
