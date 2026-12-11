package com.koala.colis

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebResourceResponse
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Collections
import kotlin.coroutines.resume

/** Ce que la page de suivi a chargé et affiché. Appelé depuis le JavaScript de la page. */
class Capture {
    private val jsons = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    @Volatile var inline: List<String> = emptyList()
    @Volatile var text = ""
    @Volatile var tables = ""
    @Volatile var title = ""
    @Volatile var lastJsonAt = 0L
    @Volatile var finished = false
    @Volatile var error: String? = null

    @JavascriptInterface
    fun json(url: String, body: String) {
        if (jsons.size < 150) jsons += url to body
        lastJsonAt = System.currentTimeMillis()
    }

    @JavascriptInterface
    fun page(text: String, scripts: String, title: String, tables: String) {
        this.text = text
        this.tables = tables
        this.title = title
        inline = runCatching { JSONArray(scripts).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
    }

    @Volatile var number = ""
    private fun mentions(b: String) = number.length >= 6 && Carrier.clean(b).contains(number)

    fun all(): List<String> = synchronized(jsons) { jsons.map { it.second } } + inline

    /** Résumé lisible pour comprendre pourquoi un transporteur n'est pas lu. */
    fun diag(url: String, r: Extract.Result?): String = buildString {
        appendLine("Koalacolis ${BuildConfig.VERSION_NAME} — diagnostic")
        appendLine("Page : $url")
        appendLine("Titre : $title")
        error?.let { appendLine("Erreur : $it") }
        r?.let { appendLine("Résultat : ${it.status.label} (${it.source}), ${it.events.size} événement(s)") }
        appendLine()
        appendLine("== Réponses JSON (${synchronized(jsons) { jsons.size }}) ==")
        synchronized(jsons) { jsons.toList() }.forEach { (u, b) ->
            appendLine("-- $u (${b.length} car.)")
            // Réponse qui cite le numéro : on la garde plus longue, c'est elle qui compte
            appendLine(b.take(if (mentions(b)) 12000 else 1500))
        }
        appendLine("== JSON intégré (${inline.size}) ==")
        inline.forEach { appendLine(it.take(1500)) }
        appendLine("== Lignes de tableaux ==")
        appendLine(tables.take(4000))
        appendLine("== Texte de la page ==")
        appendLine(text.take(6000))
    }
}

object Tracker {
    /** Services tiers inutiles au suivi (publicité, mesure d'audience, sondages, chat). */
    private val BLOCK = listOf(
        "google-analytics.com", "googletagmanager.com", "doubleclick.net", "googlesyndication.com", "facebook.net", "facebook.com",
        "adsrvr.org", "omtrdc.net", "demdex.net", "qualtrics.com", "hubspot.com", "hs-scripts.com", "hs-analytics.net", "hubapi.com",
        "hscollectedforms.net", "rokt-api.com", "rokt.com", "abtasty.com", "trustpilot.com", "tealiumiq.com", "go-mpulse.net", "akstat.io",
        "hotjar.com", "clarity.ms", "criteo.com", "criteo.net", "taboola.com", "linkedin.com", "licdn.com", "tiktok.com", "snapchat.com",
        "bing.com", "getzowie.com", "contentsquare.net", "kameleoon.eu", "quantummetric.com", "newrelic.com", "nr-data.net",
    )

    private var hookJs: String? = null
    private var grabJs: String? = null
    /** Dernier diagnostic par colis (en mémoire). */
    val diag = Collections.synchronizedMap(mutableMapOf<String, String>())

    private fun asset(ctx: Context, name: String) = ctx.assets.open(name).bufferedReader().use { it.readText() }
    fun hook(ctx: Context) = hookJs ?: asset(ctx, "hook.js").also { hookJs = it }
    /** Formulaire officiel à remplir quand le lien direct n'affiche pas le suivi (Colis Privé depuis sa refonte). */
    private val FORM = setOf(Carrier.COLISPRIVE)
    fun fillScript(ctx: Context, n: String, cp: String) =
        asset(ctx, "fill.js").replace("(NUM, CP)", "(" + org.json.JSONObject.quote(n) + ", " + org.json.JSONObject.quote(cp) + ")")

    /** Code postal à donner au transporteur : celui du colis, sinon le tien pour un colis à recevoir. */
    fun cpOf(ctx: Context, p: Parcel) = p.postcode.ifBlank {
        if (p.outgoing) "" else ctx.getSharedPreferences("koalacolis", Context.MODE_PRIVATE).getString("moncp", "") ?: ""
    }

    fun grabScript(ctx: Context) = grabJs ?: asset(ctx, "grab.js").also { grabJs = it }

    @SuppressLint("SetJavaScriptEnabled")
    fun setup(wv: WebView, cap: Capture, headless: Boolean, onFinished: () -> Unit = {}) {
        val ctx = wv.context
        val js = hook(ctx)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // Certains sites refusent les « WebView » : on se présente comme Chrome mobile
            userAgentString = userAgentString.replace("; wv", "")
            if (headless) blockNetworkImage = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.addJavascriptInterface(cap, "KoalaCap")
        val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (early) runCatching { WebViewCompat.addDocumentStartJavaScript(wv, js, setOf("*")) }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                cap.finished = false
                if (!early) view.evaluateJavascript(js, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                cap.finished = true
                onFinished()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) cap.error = error.description?.toString() ?: "erreur réseau"
            }

            // Lecture en arrière-plan : on ne charge pas pubs, statistiques ni sondages (bien plus rapide)
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!headless) return null
                val h = request.url.host ?: return null
                return if (BLOCK.any { h == it || h.endsWith(".$it") }) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.scheme ?: return true
                return s != "http" && s != "https"
            }
        }
    }

    suspend fun grab(wv: WebView) = suspendCancellableCoroutine<Unit> { c ->
        wv.evaluateJavascript(grabScript(wv.context)) { if (c.isActive) c.resume(Unit) }
    }

    /** Ouvre la page officielle sans l'afficher et en tire le suivi. */
    suspend fun fetch(ctx: Context, p: Parcel, timeoutMs: Long = 30_000): Extract.Result = withContext(Dispatchers.Main) {
        val cap = Capture().apply { number = p.number }
        val wv = WebView(ctx.applicationContext)
        setup(wv, cap, headless = true)
        // Une WebView jamais affichée a une taille nulle : certaines pages n'affichent alors rien
        wv.measure(1080, 2340); wv.layout(0, 0, 1080, 2340)
        wv.loadUrl(p.url)
        val start = System.currentTimeMillis()
        var best: Extract.Result? = null
        var stable = 0
        var finishedAt = 0L
        var filled = false
        try {
            while (System.currentTimeMillis() - start < timeoutMs) {
                delay(1000)
                val now = System.currentTimeMillis()
                val el = now - start
                if (cap.error != null && el > 6000 && cap.all().isEmpty()) break
                if (cap.finished && finishedAt == 0L) finishedAt = now
                if (!cap.finished && el < 12_000) continue
                grab(wv)
                val r = withContext(Dispatchers.Default) { Extract.run(cap.all(), cap.text, p.number, cap.tables, strict = p.carrier == Carrier.AMAZON) }
                if (r.source == "introuvable" && el > 6_000) { best = r; break }
                if (r.source == "bloque" && el > 8_000) { best = r; break }
                if (r.events.isNotEmpty() || r.status != St.UNKNOWN) {
                    stable = if (r == best) stable + 1 else 0
                    best = r
                    // Deux lectures identiques et plus rien qui arrive : c'est bon
                    if (stable >= 1 && now - cap.lastJsonAt > 1500) break
                } else if (!filled && p.carrier in FORM && finishedAt > 0 && now - finishedAt > 2_000) {
                    filled = true
                    wv.evaluateJavascript(fillScript(ctx, p.number, cpOf(ctx, p)), null)
                    finishedAt = now
                } else if (finishedAt > 0 && now - finishedAt > 12_000) break // page chargée, toujours rien : inutile d'attendre
            }
            if (best == null) { grab(wv); best = Extract.run(cap.all(), cap.text, p.number, cap.tables, strict = p.carrier == Carrier.AMAZON) }
            val r = best!!
            diag[p.id] = cap.diag(p.url, r) + "\nDurée de lecture : ${(System.currentTimeMillis() - start) / 100 / 10.0} s"
            Diags.record(ctx, p, diag[p.id]!!, if (cap.error != null && r.events.isEmpty()) null else r)
            if (r.status == St.UNKNOWN && r.events.isEmpty() && cap.error != null) throw IllegalStateException(cap.error)
            r
        } finally {
            wv.stopLoading()
            wv.destroy()
        }
    }
}
