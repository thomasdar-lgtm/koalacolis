package com.koala.colis

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    val app by lazy { AppState(applicationContext, lifecycleScope) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        Notif.channel(this)
        runCatching { Sync.schedule(applicationContext) }
        setContent { KoalacolisTheme { App(app) } }
        // Ouverture par une notification ou un partage : traité même si Android recrée l'écran,
        // puis marqué comme lu pour ne pas le rejouer à la rotation
        if (savedInstanceState == null || !intent.getBooleanExtra(DONE, false)) { app.handleIntent(intent); intent.putExtra(DONE, true) }
    }

    override fun onResume() {
        super.onResume()
        app.upd.pending?.let { app.upd.pending = null; Updater.installSafe(this, it) }
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        app.handleIntent(intent)
        intent.putExtra(DONE, true)
    }

    companion object { private const val DONE = "koalacolis.traite" }
}

@Composable
fun App(app: AppState) {
    val scope = rememberCoroutineScope()
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        app.upd.info = runCatching { Updater.check() }.getOrNull()
    }
    val checkUpdate: () -> Unit = {
        scope.launch {
            val r = runCatching { Updater.check() }
            r.onSuccess { app.upd.info = it; if (it == null) app.msg("Koalacolis ${BuildConfig.VERSION_NAME} est à jour") }
            r.onFailure { app.msg("Pas de connexion pour vérifier les mises à jour") }
        }
    }

    BackHandler(enabled = app.screen != Screen.Home) {
        app.screen = when (val s = app.screen) {
            is Screen.Web -> Screen.Detail(s.id)
            is Screen.Edit -> s.draft.id?.let { Screen.Detail(it) } ?: Screen.Home
            else -> Screen.Home
        }
    }

    Box(Modifier.fillMaxSize().background(BgBrush)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            UpdateBanner(app.upd)
            AnimatedContent(
                targetState = app.screen,
                transitionSpec = {
                    if (targetState != Screen.Home) (slideInHorizontally { it / 4 } + fadeIn()) togetherWith fadeOut()
                    else fadeIn() togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                },
                contentKey = { s -> when (s) { is Screen.Detail -> "d" + s.id; is Screen.Edit -> "e" + s.draft.id; is Screen.Web -> "w" + s.id; Screen.Home -> "h"; Screen.AmazonLogin -> "a"; Screen.Settings -> "r" } },
                label = "screen",
            ) { s ->
                when (s) {
                    Screen.Home -> HomeScreen(app, checkUpdate)
                    is Screen.Detail -> DetailScreen(app, s.id)
                    is Screen.Edit -> EditScreen(app, s.draft)
                    is Screen.Web -> WebScreen(app, s.id)
                    Screen.AmazonLogin -> AmazonLoginScreen(app)
                    Screen.Settings -> SettingsScreen(app, checkUpdate)
                }
            }
        }
    }
}
