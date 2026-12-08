package com.koala.colis

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DetailScreen(app: AppState, id: String) {
    val all by Store.state.collectAsState()
    val p = all.firstOrNull { it.id == id } ?: return
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val busy = id in app.busy

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(G.Back) { app.screen = Screen.Home }
            Spacer(Modifier.weight(1f))
            IconBtn(G.Edit) { app.edit(p) }
            IconBtn(G.More) { menu = true }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Card).border(1.dp, Line, RoundedCornerShape(24.dp)).padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CarrierBadge(p.carrier, 52.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, fontWeight = FontWeight.Black, fontSize = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(ctx, p.number); app.msg("Numéro copié") }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(p.number, color = Soft, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                                Glyph(G.Copy, Muted, 14.dp)
                            }
                            Text(p.carrier.label + if (p.outgoing) " · envoi" else " · à recevoir", color = Muted, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    StatusPill(p.status, big = true)
                    Spacer(Modifier.height(12.dp))
                    Steps(p.status, Modifier.fillMaxWidth(), 7.dp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        listOf("Annoncé", "Expédié", "En route", if (p.carrier == Carrier.MONDIAL) "Au relais" else "Livraison", "Livré").forEach {
                            Text(it, Modifier.weight(1f), color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip)
                        }
                    }
                    if (p.eta > 0 && !p.done && Pickup.deadline(p) == null) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Blue.copy(alpha = 0.12f)).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph(G.Truck, Blue, 20.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(etaLabel(p.eta), color = Blue, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                    Pickup.deadline(p)?.let { dl ->
                        val col = if (dl.daysLeft <= 1) Red else Yellow
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.12f)).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph(G.Clock, col, 20.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(Pickup.label(dl, p.outgoing), color = col, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (busy) Row(
                            Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(CardHi),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Yellow, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Lecture…", color = Soft, fontWeight = FontWeight.Bold)
                        } else Pill("Actualiser", Modifier.weight(1f), primary = true, glyph = G.Refresh) { app.refresh(id) }
                        Pill("Page web", Modifier.weight(1f), glyph = G.Link) { openInChrome(ctx, p.url) }
                    }
                    Spacer(Modifier.height(12.dp))
                    val err = p.lastError
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(if (err != null) G.Alert else G.Clock, if (err != null) Orange else Muted, 15.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                err != null -> err
                                p.lastCheck == 0L -> "Jamais vérifié"
                                else -> "Vérifié ${ago(p.lastCheck)}" + if (p.archived || p.done) "" else " · actualisation auto toutes les heures"
                            },
                            color = if (err != null) Orange else Muted, fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("Historique", fontWeight = FontWeight.Black, fontSize = 18.sp, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
                if (p.events.isEmpty()) Text(
                    "Rien de lu pour l'instant. Appuie sur Actualiser, ou ouvre la page web du transporteur.",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp), color = Soft, fontSize = 14.sp,
                )
            }
            itemsIndexed(p.events) { i, e -> EventRow(e, first = i == 0, last = i == p.events.lastIndex, color = if (i == 0) p.status.color else Line) }
        }
    }

    if (menu) ActionSheet(p.title, buildList {
        add(SheetItem(G.Copy, "Copier le numéro") { copy(ctx, p.number); app.msg("Numéro copié") })
        add(SheetItem(G.Share, "Partager le suivi") {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${p.title} — ${p.carrier.label} ${p.number}\n${p.url}"), "Partager le suivi"))
        })
        Tracker.diag[p.id]?.let { d ->
            add(SheetItem(G.Info, "Envoyer le diagnostic") {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, d), "Diagnostic"))
            })
        }
        add(SheetItem(G.Archive, if (p.archived) "Désarchiver" else "Archiver") { app.archive(p, !p.archived) })
        add(SheetItem(G.Trash, "Supprimer", danger = true) { confirmDelete = true })
    }) { menu = false }

    if (confirmDelete) KDialog("Supprimer ce colis ?", { confirmDelete = false }, buttons = {
        Pill("Annuler") { confirmDelete = false }
        Pill("Supprimer", primary = true, danger = true) { confirmDelete = false; app.delete(p) }
    }) { Text("${p.title} (${p.number}) sera retiré de Koalacolis.", color = Soft) }
}

@Composable
private fun EventRow(e: Ev, first: Boolean, last: Boolean, color: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(28.dp).fillMaxHeight().padding(top = 4.dp)) {
            if (!last) Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(2.dp).fillMaxHeight().background(Line))
            Box(Modifier.align(Alignment.TopCenter).size(if (first) 14.dp else 10.dp).clip(CircleShape).background(color))
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 16.dp)) {
            Text(e.label, color = if (first) androidx.compose.ui.graphics.Color.White else Soft, fontWeight = if (first) FontWeight.Black else FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(fmtEvent(e.t) + if (e.place.isNotBlank()) " · ${e.place}" else "", color = Muted, fontSize = 12.sp)
        }
    }
}

/** Ouvre la page de suivi dans Chrome (ou le navigateur par défaut si Chrome est absent). */
fun openInChrome(ctx: Context, url: String) {
    val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val chrome = Intent(i).setPackage("com.android.chrome")
    runCatching { ctx.startActivity(chrome) }.recoverCatching { ctx.startActivity(i) }
}

fun copy(ctx: Context, s: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Numéro de suivi", s))
}
