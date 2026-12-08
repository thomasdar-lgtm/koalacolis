package com.koala.colis

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Délai de retrait en point relais (jours calendaires après l'arrivée) :
 * Mondial Relay 5 j ; La Poste 8 j en relais commerçant, 15 j en bureau de poste, 5 j en consigne ;
 * Chronopost 7 j en relais Pickup. Autres transporteurs : 7 j, à titre indicatif.
 */
object Pickup {
    data class Deadline(val last: Long, val daysLeft: Int, val exact: Boolean)

    private fun days(p: Parcel, labels: String): Pair<Int, Boolean> {
        val n = Extract.norm(labels)
        return when (p.carrier) {
            Carrier.MONDIAL -> 5 to true
            Carrier.LAPOSTE -> when {
                Regex("consigne|locker|pick ?up station").containsMatchIn(n) -> 5 to true
                n.contains("bureau de poste") -> 15 to true
                // Message réel de La Poste (04/12/2026) : « 5 jours en consigne Pickup et 8 jours en relais commerçant »
                else -> 8 to true
            }
            Carrier.CHRONOPOST -> 7 to true
            else -> 7 to false
        }
    }

    /** Date limite de retrait, ou null si le colis n'attend pas en point relais. */
    fun deadline(p: Parcel, now: Long = System.currentTimeMillis()): Deadline? {
        if (p.status != St.PICKUP || p.archived) return null
        // Arrivée au relais : le plus ancien des derniers événements « disponible »
        var since: Long? = null
        val run = mutableListOf<Ev>()
        for (e in p.events) {
            if (Extract.statusOf(e.label) == St.PICKUP) { since = e.t; run += e } else break
        }
        val start = since ?: p.events.firstOrNull()?.t ?: p.lastCheck.takeIf { it > 0 } ?: return null
        val (d, exact) = days(p, run.joinToString(" ") { it.label + " " + it.place })
        val c = Calendar.getInstance().apply { timeInMillis = start; add(Calendar.DAY_OF_YEAR, d); set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }
        return Deadline(c.timeInMillis, dayDiff(now, c.timeInMillis), exact)
    }

    private fun dayDiff(a: Long, b: Long): Int {
        fun day(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        return Math.round((day(b) - day(a)) / 86_400_000.0).toInt()
    }

    fun label(dl: Deadline, outgoing: Boolean): String {
        val date = SimpleDateFormat("EEE d MMM", Locale.FRENCH).format(Date(dl.last))
        val who = if (outgoing) "L'acheteur a" else "Tu as"
        val approx = if (dl.exact) "" else " (environ)"
        return when {
            dl.daysLeft < 0 -> "Délai de retrait dépassé$approx : retour à l'expéditeur probable"
            dl.daysLeft == 0 -> "Dernier jour pour le retirer : aujourd'hui$approx"
            dl.daysLeft == 1 -> "$who jusqu'à demain ($date)$approx pour le retirer"
            else -> "$who jusqu'au $date$approx pour le retirer · encore ${dl.daysLeft} jours"
        }
    }

    /** Rappels la veille et le jour J, une seule fois chacun, en journée. Colis à recevoir seulement. */
    fun remind(ctx: Context) {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (h !in 8..20) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val prefs = ctx.getSharedPreferences("koalacolis", Context.MODE_PRIVATE)
        val done = prefs.getStringSet("rappels", emptySet())!!.toMutableSet()
        for (p in Store.state.value) {
            if (p.outgoing) continue
            val dl = deadline(p) ?: continue
            if (dl.daysLeft !in 0..1) continue
            val key = "${p.id}:${dl.last / 86_400_000}:${dl.daysLeft}"
            if (key in done) continue
            done += key
            Notif.channel(ctx)
            val open = PendingIntent.getActivity(
                ctx, p.id.hashCode() + 7,
                Intent(ctx, MainActivity::class.java).putExtra(Notif.EXTRA, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(ctx, Notif.CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(if (dl.daysLeft == 0) "${p.title} : dernier jour au relais !" else "${p.title} : à retirer avant demain soir")
                .setContentText(label(dl, false))
                .setContentIntent(open).setAutoCancel(true).build()
            runCatching { NotificationManagerCompat.from(ctx).notify(p.id.hashCode() + 7, n) }
        }
        prefs.edit().putStringSet("rappels", done.toList().takeLast(200).toSet()).apply()
    }
}
