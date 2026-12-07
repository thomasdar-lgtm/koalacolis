package com.koala.colis

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(app: AppState, start: Draft) {
    var d by remember(start) { mutableStateOf(start) }
    val ctx = LocalContext.current
    val detected = Carrier.detect(d.number)
    val order = (detected + Carrier.entries).distinct()

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(G.Back) { app.screen = d.id?.let { Screen.Detail(it) } ?: Screen.Home }
            Spacer(Modifier.width(6.dp))
            Text(if (d.id == null) "Nouveau colis" else "Modifier le colis", fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Field(
                d.number, { d = d.copy(number = it.uppercase().filter { c -> c.isLetterOrDigit() || c == ' ' }) }, "Numéro de suivi",
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                trailing = { Row {
                    IconBtn(G.Scan, Yellow) {
                        GmsBarcodeScanning.getClient(ctx).startScan()
                            .addOnSuccessListener { b ->
                                val g = ShareParser.fromBarcode(b.rawValue ?: "")
                                if (g == null) app.msg("Ce code-barres ne contient pas de numéro de suivi")
                                else d = d.copy(number = g.number, carrier = g.carrier ?: d.carrier, postcode = g.postcode.ifEmpty { d.postcode })
                            }
                            .addOnFailureListener { app.msg("Scanner indisponible : ${it.message ?: "réessaie dans un instant"}") }
                    }
                    IconBtn(G.Paste, Yellow) {
                        val clip = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                        val txt = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        val g = ShareParser.parse(txt)
                        if (g == null) app.msg("Pas de numéro de suivi dans le presse-papiers")
                        else d = d.copy(number = g.number, carrier = g.carrier ?: d.carrier, postcode = g.postcode.ifEmpty { d.postcode })
                    }
                } },
            )
            Spacer(Modifier.height(12.dp))
            Field(d.name, { d = d.copy(name = it) }, "Nom (facultatif)", placeholder = "Ex. : lot Pokémon pour Julie")
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DirCard(G.In, "Je reçois", !d.outgoing, Modifier.weight(1f)) { d = d.copy(outgoing = false, postcode = d.postcode.ifEmpty { app.lastPostcode() }) }
                DirCard(G.Out, "J'envoie", d.outgoing, Modifier.weight(1f)) { d = d.copy(outgoing = true, postcode = if (d.postcode == app.lastPostcode()) "" else d.postcode) }
            }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Transporteur", fontWeight = FontWeight.Black, fontSize = 16.sp)
                Spacer(Modifier.width(10.dp))
                if (d.number.length >= 6 && d.carrier == null && detected.firstOrNull() != Carrier.OTHER)
                    Text("détecté d'après le numéro", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                order.forEach { c -> Chip(c.label, d.chosen == c, c.bg.takeIf { c != Carrier.OTHER && d.chosen != c }) { d = d.copy(carrier = c) } }
            }
            if (d.chosen.needsCp) {
                Spacer(Modifier.height(16.dp))
                Field(
                    d.postcode, { d = d.copy(postcode = it.uppercase().filter { c -> c.isLetterOrDigit() || c == ' ' || c == '-' }.take(10)) }, "Code postal du destinataire",
                    keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                )
                Text(
                    if (d.outgoing) "Celui de l'acheteur, indiqué sur le bordereau (France ou étranger)." else "Le tien, en général.",
                    Modifier.padding(start = 6.dp, top = 6.dp), color = Muted, fontSize = 12.sp,
                )
            }
            if (d.chosen == Carrier.OTHER) Text(
                "Suivi universel : Koalacolis interroge un site qui regroupe la plupart des transporteurs.",
                Modifier.padding(start = 6.dp, top = 10.dp), color = Muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
        Pill(
            if (d.id == null) "Enregistrer et suivre" else "Enregistrer",
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), primary = true, glyph = G.Check,
            enabled = Carrier.clean(d.number).length >= 6,
        ) { app.save(d) }
    }
}

@Composable
private fun DirCard(g: G, label: String, sel: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(54.dp).clip(RoundedCornerShape(16.dp)).background(if (sel) Yellow else Card)
            .border(1.dp, if (sel) Color.Transparent else Line, RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Glyph(g, if (sel) Navy else Soft, 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, color = if (sel) Navy else Soft, fontWeight = FontWeight.Black, fontSize = 15.sp)
    }
}
