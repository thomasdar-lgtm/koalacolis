package com.koala.colis

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** Écran des réglages : une page à part (pas de menu qui se ferme en faisant défiler), rangée par groupes. */
@Composable
fun SettingsScreen(app: AppState, checkUpdate: () -> Unit) {
    val ctx = LocalContext.current
    var detectOn by remember { mutableStateOf(Suggestions.enabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { detectOn = Suggestions.enabled(ctx) }
    var showSources by remember { mutableStateOf(false) }
    var showCp by remember { mutableStateOf(false) }
    var diags by remember { mutableStateOf(Diags.count(ctx)) }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { Backup.write(ctx, uri) }
            .onSuccess { app.msg("Sauvegarde faite : $it colis") }
            .onFailure { app.msg("Sauvegarde impossible : ${it.message}") }
    }
    val openFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { Backup.read(ctx, uri) }
            .onSuccess { app.msg(if (it == 0) "Rien à restaurer : tous ces colis sont déjà là" else "$it colis restaurés") }
            .onFailure { app.msg("Restauration impossible : ${it.message}") }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(G.Back) { app.screen = Screen.Home }
            Text("Réglages", fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Group("Ajout automatique")
            Item(G.Bell, "Détection des colis",
                if (detectOn) "Repère les numéros de suivi dans tes notifications" else "Désactivée — touche pour l'activer", on = detectOn) {
                Suggestions.openSettings(ctx)
            }
            Item(G.Info, "Applis surveillées", "Où chercher : Gmail, Vinted, SMS…") { showSources = true }

            Group("Suivi")
            Item(G.Pin, "Mon code postal",
                (if (app.myCp.isEmpty()) "À renseigner" else app.myCp) + " · pour Mondial Relay et Colis Privé") { showCp = true }
            Item(G.Link, "Compte Amazon", "Se connecter pour suivre tes commandes") { app.screen = Screen.AmazonLogin }
            Item(G.Archive, "Afficher les archives", "Colis livrés que tu as rangés", on = app.showArchived) { app.showArchived = !app.showArchived }

            Group("Sauvegarde")
            Item(G.Backup, "Sauvegarder les colis", "Dans un fichier ou sur Google Drive") { saveTo.launch(Backup.fileName()) }
            Item(G.Restore, "Restaurer une sauvegarde", "Ajoute les colis absents de la liste") {
                openFrom.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
            }

            Group("Application")
            Item(G.Refresh, "Vérifier les mises à jour", "Version installée : ${BuildConfig.VERSION_NAME}") { checkUpdate() }
            // Diagnostics : une seule ligne (envoyer en la touchant, effacer avec la corbeille)
            if (diags > 0) Item(G.Share, "Envoyer les diagnostics", "$diags colis enregistrés", trail = {
                IconBtn(G.Trash, Red, 40) { Diags.clear(ctx); diags = 0; app.msg("Diagnostics effacés") }
            }) { Diags.share(ctx) }
        }
    }

    if (showSources) SourcesDialog { showSources = false }
    if (showCp) {
        var v by remember { mutableStateOf(app.myCp) }
        KDialog("Mon code postal", { showCp = false }, buttons = {
            Pill("Annuler") { showCp = false }
            Pill("Enregistrer", primary = true, enabled = v.length == 5) { app.saveMyCp(v); showCp = false; app.msg("Code postal enregistré : $v") }
        }) {
            Column {
                Text("Utilisé pour les colis que tu reçois (Mondial Relay, Colis Privé). Jamais celui d'un acheteur.", color = Soft, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Field(v, { v = it.filter(Char::isDigit).take(5) }, "Code postal",
                    keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            }
        }
    }
}

@Composable
private fun Group(t: String) = Text(
    t.uppercase(), Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 0.dp),
    color = Muted, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.2.sp,
)

/** Une ligne de réglage ; `on` non nul = interrupteur à droite. */
@Composable
private fun Item(g: G, label: String, sub: String?, on: Boolean? = null, danger: Boolean = false, trail: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(g, if (danger) Red else Yellow, 22.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = if (danger) Red else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
        }
        if (on != null) Switch(
            checked = on, onCheckedChange = { onClick() },
            colors = SwitchDefaults.colors(checkedThumbColor = Navy, checkedTrackColor = Yellow),
        )
        trail?.invoke()
    }
}
