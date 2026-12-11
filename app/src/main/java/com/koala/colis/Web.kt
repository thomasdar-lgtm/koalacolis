package com.koala.colis

import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Page officielle affichée dans l'appli ; le statut y est lu automatiquement. */
@Composable
fun WebScreen(app: AppState, id: String) {
    val p = remember(id) { Store.get(id) } ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cap = remember { Capture().apply { number = p.number } }
    var reading by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var auto by remember { mutableStateOf<Job?>(null) }

    val wv = remember {
        WebView(ctx).also { w ->
            Tracker.setup(w, cap, headless = false) {
                loading = false
                auto?.cancel()
                auto = scope.launch { delay(3500); read(w, cap, p, silent = true, app) }
            }
            w.loadUrl(p.url)
        }
    }
    DisposableEffect(Unit) { onDispose { auto?.cancel(); wv.stopLoading(); wv.destroy() } }

    fun manual() {
        if (reading) return
        reading = true
        scope.launch { read(wv, cap, p, silent = false, app); reading = false }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(G.Back) { app.screen = Screen.Detail(id) }
            Column(Modifier.weight(1f)) {
                Text(p.carrier.label, fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p.number, color = Muted, fontSize = 12.sp, maxLines = 1)
            }
            IconBtn(G.Refresh) { loading = true; wv.reload() }
            Spacer(Modifier.width(4.dp))
            Pill(if (reading) "Lecture…" else "Lire le statut", primary = true, enabled = !reading) { manual() }
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxSize(), color = Yellow, trackColor = Color.Transparent)
        }
        AndroidView({ wv }, Modifier.fillMaxSize())
    }
}

private suspend fun read(w: WebView, cap: Capture, p: Parcel, silent: Boolean, app: AppState) {
    Tracker.grab(w)
    val r = withContext(Dispatchers.Default) { Extract.run(cap.all(), cap.text, p.number, cap.tables, strict = p.carrier == Carrier.AMAZON) }
    Tracker.diag[p.id] = cap.diag(p.url, r)
    Diags.record(w.context, p, Tracker.diag[p.id]!!, r)
    if (r.events.isEmpty() && r.status == St.UNKNOWN) {
        if (r.source == "introuvable") {
            Store.update(p.id) { q -> (if (q.events.isEmpty()) q.copy(status = St.UNKNOWN) else q).copy(lastCheck = System.currentTimeMillis(), lastError = Sync.notFoundMsg(q)) }
            if (!silent) app.msg("Le transporteur ne connaît pas ce colis (pour l'instant)")
        } else if (!silent) app.msg("Statut pas trouvé sur cette page. Envoie le diagnostic depuis la fiche du colis pour que je l'améliore.")
        return
    }
    val old = Store.get(p.id) ?: return
    val events = r.events.ifEmpty { old.events }
    val changed = r.status != old.status || events.firstOrNull() != old.events.firstOrNull()
    Store.update(p.id) { it.copy(status = r.status, events = events, lastCheck = System.currentTimeMillis(), lastError = null, eta = r.eta) }
    if (changed || !silent) app.msg("Statut lu : ${r.status.label}" + if (r.events.isNotEmpty()) " (${r.events.size} étapes)" else "")
}

/** Connexion à Amazon dans l'appli (une fois) : la session sert ensuite au suivi des commandes. */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
fun AmazonLoginScreen(app: AppState) {
    val ctx = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    val wv = remember {
        WebView(ctx).also { w ->
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.userAgentString = w.settings.userAgentString.replace("; wv", "")
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
            w.webViewClient = object : android.webkit.WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) { loading = false }
            }
            w.loadUrl("https://www.amazon.fr/gp/css/order-history")
        }
    }
    DisposableEffect(Unit) { onDispose { android.webkit.CookieManager.getInstance().flush(); wv.stopLoading(); wv.destroy() } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(G.Back) { app.screen = Screen.Home }
            Column(Modifier.weight(1f)) {
                Text("Connexion Amazon", fontWeight = FontWeight.Black, fontSize = 16.sp)
                Text("Connecte-toi, puis touche Terminé quand tu vois tes commandes", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Pill("Terminé", primary = true) {
                android.webkit.CookieManager.getInstance().flush()
                app.screen = Screen.Home
                app.refreshAll()
            }
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.fillMaxWidth().height(3.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxSize(), color = Yellow, trackColor = Color.Transparent)
        }
        AndroidView({ wv }, Modifier.fillMaxSize())
    }
}
