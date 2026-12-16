package com.koala.colis

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CarrierBadge(c: Carrier, size: Dp = 46.dp) {
    val ctx = LocalContext.current
    LaunchedEffect(c) { Logos.ensure(ctx, c) }
    val logo = Logos.images[c]
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.4f)).background(if (logo != null) Color.White else c.bg), contentAlignment = Alignment.Center) {
        if (logo != null) Image(logo, c.label, Modifier.fillMaxSize().padding(size / 7), contentScale = ContentScale.Fit)
        else Text(c.short, color = c.fg, fontWeight = FontWeight.Black, fontSize = (size.value * (if (c.short.length > 2) 0.3f else 0.36f)).sp, maxLines = 1)
    }
}

@Composable
fun StatusPill(st: St, big: Boolean = false) {
    Text(
        st.label,
        Modifier.clip(RoundedCornerShape(50)).background(st.color.copy(alpha = 0.16f)).padding(horizontal = if (big) 14.dp else 10.dp, vertical = if (big) 6.dp else 3.dp),
        color = st.color, fontWeight = FontWeight.Bold, fontSize = if (big) 15.sp else 12.sp, maxLines = 1,
    )
}

/** Barre de progression en 5 étapes. */
@Composable
fun Steps(st: St, modifier: Modifier = Modifier, h: Dp = 5.dp) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 0..4) {
            val on = st != St.UNKNOWN && i <= st.step
            Box(Modifier.weight(1f).height(h).clip(RoundedCornerShape(h)).background(if (on) st.color else Line))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(app: AppState, checkUpdate: () -> Unit) {
    val all by Store.state.collectAsState()
    var showArchived by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var showCp by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var detectOn by remember { mutableStateOf(Suggestions.enabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { detectOn = Suggestions.enabled(ctx) }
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
    var searching by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val mine = all.filter { it.outgoing == (app.tab == 1) && Search.matches(it, q) }
    val running = mine.filter { !it.archived && !it.done }.sortedByDescending { it.lastTime }
    val delivered = mine.filter { !it.archived && it.done }.sortedByDescending { it.lastTime }
    val archived = mine.filter { it.archived }.sortedByDescending { it.lastTime }
    val showArch = showArchived || q.isNotBlank() // une recherche fouille aussi les archives

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(26)
                Spacer(Modifier.weight(1f))
                if (app.refreshingAll) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = Yellow, strokeWidth = 2.5.dp)
                } else IconBtn(G.Refresh) { app.refreshAll() }
                IconBtn(if (searching) G.Close else G.Search) { searching = !searching; if (!searching) q = "" }
                IconBtn(G.More) { app.menu = true }
            }
            // Onglets
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(4.dp),
            ) {
                listOf(G.In to "À recevoir", G.Out to "Envoyés").forEachIndexed { i, (g, label) ->
                    val sel = app.tab == i
                    val n = all.count { it.outgoing == (i == 1) && !it.archived && !it.done }
                    Row(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (sel) Yellow else Color.Transparent)
                            .clickable { app.tab = i },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Glyph(g, if (sel) Navy else Soft, 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(label, color = if (sel) Navy else Soft, fontWeight = FontWeight.Black, fontSize = 15.sp)
                        if (n > 0) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "$n", Modifier.clip(CircleShape).background(if (sel) Navy else CardHi).padding(horizontal = 7.dp, vertical = 1.dp),
                                color = if (sel) Yellow else Soft, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            if (searching) Field(
                q, { q = it }, "Rechercher", placeholder = "Nom, numéro ou transporteur",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
            )
            val sugg by Suggestions.state.collectAsState()
            // Encadré en tête de liste : il défile avec les colis au lieu de rester fixe par-dessus
            val header: (@Composable (Dp) -> Unit)? = when {
                sugg.isNotEmpty() -> { pad -> SuggestionBox(sugg, app, pad) }
                !detectOn && app.detectHint -> { pad -> DetectHint(app, pad) }
                else -> null
            }
            PullToRefreshBox(isRefreshing = app.refreshingAll, onRefresh = { app.refreshAll() }, modifier = Modifier.weight(1f)) {
                if (running.isEmpty() && delivered.isEmpty() && (archived.isEmpty() || !showArch)) Column(Modifier.fillMaxSize()) {
                    header?.invoke(16.dp)
                    if (q.isNotBlank()) Empty("Aucun résultat", "Rien ne correspond à « $q » dans cet onglet.", Modifier.weight(1f), glyph = G.Search) {}
                    else Empty(
                        if (app.tab == 0) "Aucun colis à recevoir" else "Aucun envoi en cours",
                        "Ajoute un numéro de suivi, ou partage un SMS, un mail ou un lien de suivi vers Koalacolis.",
                        Modifier.weight(1f),
                    ) {
                        Pill("Ajouter un colis", primary = true, glyph = G.Plus) { app.newParcel() }
                        if (archived.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Pill("Voir les archives (${archived.size})", glyph = G.Archive) { showArchived = true }
                        }
                    }
                } else LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (header != null) item(key = "entete") { header(0.dp) }
                    items(running, key = { it.id }) { SwipeArchive(it, app) { ParcelCard(it, it.id in app.busy) { app.open(it.id) } } }
                    if (delivered.isNotEmpty()) {
                        item { Section("Livrés", "Tout archiver") { app.quickArchive(delivered.map { it.id }) } }
                        items(delivered, key = { it.id }) { SwipeArchive(it, app) { ParcelCard(it, it.id in app.busy, dim = true) { app.open(it.id) } } }
                    }
                    if (archived.isNotEmpty()) {
                        if (showArch) {
                            item { Section("Archivés") }
                            items(archived, key = { it.id }) { ParcelCard(it, false, dim = true) { app.open(it.id) } }
                        } else item {
                            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                                Pill("Voir les archives (${archived.size})", glyph = G.Archive) { showArchived = true }
                            }
                        }
                    }
                }
            }
        }
        UndoBar(app, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp))
        Row(
            Modifier.align(Alignment.BottomEnd).padding(20.dp).height(56.dp).clip(RoundedCornerShape(28.dp)).background(Yellow)
                .clickable { app.newParcel() }.padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(G.Plus, Navy, 22.dp)
            Spacer(Modifier.width(10.dp))
            Text("Ajouter", color = Navy, fontWeight = FontWeight.Black, fontSize = 16.sp)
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

    if (app.menu) GroupSheet("Réglages", listOf(
        SheetGroup("Affichage", listOf(
            SheetItem(G.Archive, if (showArchived) "Masquer les archives" else "Afficher les archives",
                sub = "Colis livrés que tu as rangés") { showArchived = !showArchived },
        )),
        SheetGroup("Ajout automatique", listOf(
            SheetItem(G.Bell, "Détection des colis",
                sub = if (detectOn) "Activée : les numéros de suivi de tes notifications sont proposés" else "Désactivée — touche pour l'activer") { Suggestions.openSettings(ctx) },
            SheetItem(G.Info, "Applis surveillées", sub = "Choisir où chercher (Gmail, Vinted…)") { showSources = true },
        )),
        SheetGroup("Suivi", listOf(
            SheetItem(G.Pin, "Mon code postal",
                sub = (if (app.myCp.isEmpty()) "À renseigner" else app.myCp) + " · pour Mondial Relay et Colis Privé") { showCp = true },
            SheetItem(G.Link, "Compte Amazon", sub = "Se connecter pour suivre tes commandes") { app.screen = Screen.AmazonLogin },
        )),
        SheetGroup("Sauvegarde", listOf(
            SheetItem(G.Backup, "Sauvegarder les colis", sub = "Dans un fichier ou sur Google Drive") { saveTo.launch(Backup.fileName()) },
            SheetItem(G.Restore, "Restaurer une sauvegarde", sub = "Ajoute les colis absents de la liste") {
                openFrom.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
            },
        )),
        SheetGroup("Application", listOf(
            SheetItem(G.Refresh, "Vérifier les mises à jour", sub = "Version installée : ${BuildConfig.VERSION_NAME}") { checkUpdate() },
        )),
        SheetGroup("Dépannage", Diags.count(ctx).let { n ->
            if (n == 0) emptyList() else listOf(
                SheetItem(G.Share, "Envoyer les diagnostics", sub = "$n colis enregistrés") { Diags.share(ctx) },
                SheetItem(G.Trash, "Effacer les diagnostics", danger = true) { Diags.clear(ctx); app.msg("Diagnostics effacés") },
            )
        }),
    )) { app.menu = false }
}

@Composable
private fun Section(t: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t.uppercase(), Modifier.weight(1f), color = Muted, fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 1.2.sp)
        if (action != null) Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onAction).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(G.Archive, Yellow, 15.dp)
            Spacer(Modifier.width(6.dp))
            Text(action, color = Yellow, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

/** Glisser une carte vers la gauche ou la droite : le colis part dans les archives (« Annuler » possible). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeArchive(p: Parcel, app: AppState, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v != SwipeToDismissBoxValue.Settled) app.quickArchive(listOf(p.id))
        false // la carte disparaît d'elle-même de la liste ; « Annuler » la fait revenir intacte
    })
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)).background(Yellow.copy(alpha = 0.18f)).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(G.Archive, Yellow, 22.dp)
                Spacer(Modifier.weight(1f))
                Text("Archiver", color = Yellow, fontWeight = FontWeight.Black)
                Spacer(Modifier.weight(1f))
                Glyph(G.Archive, Yellow, 22.dp)
            }
        },
    ) { content() }
}

@Composable
fun UndoBar(app: AppState, modifier: Modifier = Modifier) {
    val ids = app.undo
    if (ids.isEmpty()) return
    LaunchedEffect(ids) { kotlinx.coroutines.delay(5000); if (app.undo == ids) app.undo = emptyList() }
    Row(
        modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardHi).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (ids.size > 1) "${ids.size} colis archivés" else "Colis archivé", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        Text("ANNULER", Modifier.clip(RoundedCornerShape(10.dp)).clickable { app.undoArchive() }.padding(horizontal = 12.dp, vertical = 10.dp),
            color = Yellow, fontWeight = FontWeight.Black, fontSize = 14.sp)
    }
}

@Composable
fun ParcelCard(p: Parcel, busy: Boolean, dim: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).border(1.dp, Line.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).alpha(if (dim) 0.72f else 1f),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            CarrierBadge(p.carrier)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, Modifier.weight(1f), fontWeight = FontWeight.Black, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text(ago(p.lastTime), color = Muted, fontSize = 12.sp)
                }
                Text(p.number, color = Muted, fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                val last = p.events.firstOrNull()
                Text(
                    last?.label ?: (p.lastError ?: "Pas encore d'information"),
                    color = if (last == null && p.lastError != null) Orange else Soft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (p.eta > 0 && !p.done && Pickup.deadline(p) == null) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(G.Truck, Blue, 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(etaLabel(p.eta), color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                Pickup.deadline(p)?.let { dl ->
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(G.Clock, if (dl.daysLeft <= 1) Red else Yellow, 14.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(Pickup.label(dl, p.outgoing), color = if (dl.daysLeft <= 1) Red else Yellow, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Barre sur toute la largeur, sous le statut : même taille sur toutes les cartes
                StatusPill(p.status)
                Spacer(Modifier.height(8.dp))
                Steps(p.status, Modifier.fillMaxWidth())
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = Yellow, trackColor = Color.Transparent)
    }
}

@Composable
private fun SuggestionBox(list: List<Suggestion>, app: AppState, pad: Dp) {
    val ctx = LocalContext.current
    Column(
        Modifier.padding(horizontal = pad, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card)
            .border(1.5.dp, Yellow.copy(alpha = 0.7f), RoundedCornerShape(20.dp)).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(G.Bell, Yellow, 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(if (list.size > 1) "${list.size} colis repérés" else "Colis repéré", color = Yellow, fontWeight = FontWeight.Black, fontSize = 15.sp)
        }
        list.take(3).forEach { s ->
            val c = s.carrier ?: Carrier.detect(s.number).first()
            var open by remember(s.number) { mutableStateOf(false) }
            val src = Suggestions.appName(ctx, s.source)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CarrierBadge(c, 38.dp)
                Spacer(Modifier.width(10.dp))
                // Toucher le texte : message complet
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { open = !open }) {
                    Text(s.number, fontWeight = FontWeight.Black, fontSize = 15.sp, maxLines = 1)
                    Text(
                        (if (s.outgoing) "Envoi · " else "") + "vu dans $src · ${ago(s.t)}",
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (s.title.isNotEmpty()) Text("De : ${s.title}", color = Soft, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        s.excerpt.removePrefix(s.title).trimStart(' ', ':', '-', '—', '·').trim().ifEmpty { s.excerpt }, color = Soft, fontSize = 12.sp,
                        maxLines = if (open) 8 else 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(if (open) "Réduire" else "Voir le message", color = Yellow, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                IconBtn(G.Close, Muted, 40) { Suggestions.remove(s.number, forget = true) }
                IconBtn(G.Plus, Navy, 40, bg = Yellow) { app.addSuggestion(s) }
            }
        }
    }
}

@Composable
private fun DetectHint(app: AppState, pad: Dp) {
    val ctx = LocalContext.current
    Row(
        Modifier.padding(horizontal = pad, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card)
            .clickable { Suggestions.openSettings(ctx) }.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(G.Bell, Yellow, 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Ajout automatique des colis", fontWeight = FontWeight.Black, fontSize = 14.sp)
            Text("Autorise Koalacolis à lire tes notifications pour repérer les numéros de suivi (SMS, mails, Vinted…).", color = Muted, fontSize = 12.sp)
        }
        IconBtn(G.Close, Muted, 40) { app.hideDetectHint() }
    }
}

object Search {
    /** Recherche sans tenir compte des accents ni des majuscules ; le numéro se cherche aussi sans espaces. */
    fun matches(p: Parcel, q: String): Boolean {
        val n = Extract.norm(q).trim()
        if (n.isEmpty()) return true
        val hay = Extract.norm(listOf(p.name, p.carrier.label, p.events.firstOrNull()?.label ?: "").joinToString(" "))
        return n.split(' ').filter { it.isNotEmpty() }.all { w -> hay.contains(w) || p.number.contains(Carrier.clean(w)) && Carrier.clean(w).isNotEmpty() }
    }
}
