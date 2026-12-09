package com.koala.colis

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Applis dont les notifications sont lues pour repérer des colis. Outlook (boîte pro) est coupé par défaut. */
object Sources {
    private const val OFF = "src_off"
    private const val SEEN = "src_seen"
    private val defaultOff = setOf("com.microsoft.office.outlook")
    private val known = listOf(
        "com.google.android.gm", "com.microsoft.office.outlook", "fr.vinted",
        "com.samsung.android.messaging", "com.google.android.apps.messaging",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("koalacolis", Context.MODE_PRIVATE)
    private fun off(ctx: Context): Set<String> = prefs(ctx).getStringSet(OFF, null) ?: defaultOff

    fun allowed(ctx: Context, pkg: String) = pkg !in off(ctx)

    fun seen(ctx: Context, pkg: String) {
        val s = prefs(ctx).getStringSet(SEEN, emptySet())!!
        if (pkg !in s) prefs(ctx).edit().putStringSet(SEEN, s + pkg).apply()
    }

    fun set(ctx: Context, pkg: String, on: Boolean) {
        val o = off(ctx)
        prefs(ctx).edit().putStringSet(OFF, if (on) o - pkg else o + pkg).apply()
        // Coupée : ses colis repérés en attente disparaissent
        if (!on) Suggestions.state.value.filter { it.source == pkg }.forEach { Suggestions.remove(it.number, forget = false) }
    }

    private fun installed(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    /** Applis connues installées + celles qui ont déjà proposé un colis. */
    fun list(ctx: Context): List<String> =
        (known.filter { installed(ctx, it) } + prefs(ctx).getStringSet(SEEN, emptySet())!! + off(ctx).filter { installed(ctx, it) })
            .distinct().sortedBy { Suggestions.appName(ctx, it).lowercase() }
}

@Composable
fun SourcesDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val apps = remember(tick) { Sources.list(ctx) }
    KDialog("Applis surveillées", onClose, buttons = { Pill("Fermer", primary = true) { onClose() } }) {
        Column {
            Text("Seules les notifications des applis activées sont lues pour repérer des colis.", color = Soft, fontSize = 13.sp)
            apps.forEach { pkg ->
                val on = remember(tick) { Sources.allowed(ctx, pkg) }
                Row(
                    Modifier.fillMaxWidth().clickable { Sources.set(ctx, pkg, !on); tick++ }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(Suggestions.appName(ctx, pkg), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Switch(
                        checked = on, onCheckedChange = { Sources.set(ctx, pkg, it); tick++ },
                        colors = SwitchDefaults.colors(checkedThumbColor = Navy, checkedTrackColor = Yellow),
                    )
                }
            }
        }
    }
}
