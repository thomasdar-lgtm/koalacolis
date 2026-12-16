package com.koala.colis

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Numéro de suivi repéré dans une notification (SMS, mail, appli Vinted, transporteur…). */
data class Suggestion(
    val number: String,
    val carrier: Carrier?,
    val postcode: String,
    val outgoing: Boolean,
    val source: String,
    val excerpt: String,
    val t: Long = System.currentTimeMillis(),
    /** Titre de la notification (expéditeur du mail, nom du contact…). */
    val title: String = "",
    /** Clé de la notification d'origine, pour la rouvrir tant qu'elle est affichée. */
    val key: String = "",
)

object Detector {
    private val context = Regex(
        "(?<![a-z])(colis|suivi|suivre|livraison|livre|expedi|envoi|relais|parcel|tracking|track|commande|transporteur|bordereau|" +
            "chronopost|colissimo|la poste|mondial relay|dpd|gls|ups|dhl|fedex|colis prive|vinted|shipment|delivery)"
    )
    private val strong = Regex("(?<![a-z])(colis|suivi|suivre|relais|tracking|transporteur|bordereau|chronopost|colissimo|mondial relay|dpd|gls|ups|dhl|fedex|colis prive|parcel)")
    private val outgoingHint = Regex("(?<![a-z])(tu as vendu|vous avez vendu|a expedier|bordereau|envoie le colis|envoyer le colis|depose ton colis|deposez votre colis|ton acheteur|votre acheteur)")

    /** Ignore les applis qui n'ont rien à voir (et la nôtre). */
    private val ignored = setOf("com.koala.colis", "android", "com.android.systemui")

    fun find(text: String, pkg: String): Suggestion? {
        if (pkg in ignored) return null
        val n = Extract.norm(text)
        if (!context.containsMatchIn(n)) return null
        val g = ShareParser.parse(text) ?: return null
        // Une simple suite de chiffres sans transporteur reconnu : trop risqué (codes, références…)
        val c = g.carrier ?: Carrier.detect(g.number).firstOrNull()
        if (c == null || (c == Carrier.OTHER && g.carrier == null)) return null
        // Que des chiffres : il faut un vrai mot de suivi (pas juste « commande n° … »)
        if (g.carrier == null && g.number.all { it.isDigit() } && !strong.containsMatchIn(n)) return null
        return Suggestion(g.number, g.carrier, g.postcode, outgoingHint.containsMatchIn(n), pkg, text.replace(Regex("\\s+"), " ").take(400))
    }
}

/** Colis repérés en attente de ta décision (Ajouter / Ignorer). */
object Suggestions {
    private var file: File? = null
    private val _state = MutableStateFlow<List<Suggestion>>(emptyList())
    val state: StateFlow<List<Suggestion>> = _state
    private val dismissed = mutableSetOf<String>()

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "detectes.json"); file = f
        runCatching {
            val o = JSONObject(f.readText())
            val a = o.getJSONArray("list")
            _state.value = (0 until a.length()).map { i ->
                val s = a.getJSONObject(i)
                Suggestion(
                    s.getString("n"), s.optString("c").ifEmpty { null }?.let { runCatching { Carrier.valueOf(it) }.getOrNull() },
                    s.optString("cp"), s.optBoolean("out"), s.optString("src"), s.optString("x"), s.optLong("t"),
                    s.optString("ti"), s.optString("k"),
                )
            }
            val d = o.getJSONArray("dismissed"); for (i in 0 until d.length()) dismissed += d.getString(i)
        }
    }

    /** Ajoute si nouveau. Renvoie true si c'est vraiment un nouveau colis. */
    @Synchronized
    fun offer(s: Suggestion): Boolean {
        if (s.number in dismissed || _state.value.any { it.number == s.number }) return false
        if (Store.state.value.any { it.number == s.number }) return false
        save(listOf(s) + _state.value.take(19))
        return true
    }

    @Synchronized
    fun remove(number: String, forget: Boolean) {
        if (forget) dismissed += number
        save(_state.value.filterNot { it.number == number })
    }

    private fun save(list: List<Suggestion>) {
        _state.value = list
        val f = file ?: return
        f.writeText(JSONObject().apply {
            put("list", JSONArray().apply {
                list.forEach { s ->
                    put(JSONObject().put("n", s.number).put("c", s.carrier?.name ?: "").put("cp", s.postcode).put("out", s.outgoing)
                        .put("src", s.source).put("x", s.excerpt).put("t", s.t).put("ti", s.title).put("k", s.key))
                }
            })
            put("dismissed", JSONArray(dismissed.toList().takeLast(300)))
        }.toString())
    }

    /** Liens vers le mail / message d'origine, gardés tant que l'appli tourne. */
    val origins = java.util.concurrent.ConcurrentHashMap<String, PendingIntent>()

    /**
     * Rouvre le message où le colis a été repéré : la notification d'origine (mail précis) si on l'a encore,
     * sinon l'appli d'où elle venait. Renvoie false si rien n'a pu s'ouvrir.
     */
    fun openOrigin(ctx: Context, s: Suggestion): Boolean {
        val pi = origins[s.number]
            ?: s.key.takeIf { it.isNotEmpty() }?.let { k ->
                runCatching { NotifWatcher.instance?.activeNotifications?.firstOrNull { it.key == k }?.notification?.contentIntent }.getOrNull()
            }
        if (pi != null && runCatching {
                val opts = if (android.os.Build.VERSION.SDK_INT >= 34) android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
                pi.send(ctx, 0, null, null, null, null, opts)
            }.isSuccess) return true
        val launch = ctx.packageManager.getLaunchIntentForPackage(s.source) ?: return false
        return runCatching { ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    fun appName(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    fun enabled(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(ComponentName(ctx, NotifWatcher::class.java).flattenToString())
    }

    fun openSettings(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Lit les notifications qui arrivent pour y repérer des numéros de suivi. */
class NotifWatcher : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val ctx = applicationContext
        Store.init(ctx); Suggestions.init(ctx)
        val e = sbn.notification.extras
        val text = listOfNotNull(
            e.getCharSequence(Notification.EXTRA_TITLE), e.getCharSequence(Notification.EXTRA_TEXT),
            e.getCharSequence(Notification.EXTRA_BIG_TEXT), e.getCharSequence(Notification.EXTRA_SUB_TEXT),
        ).joinToString("\n") + (e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n", prefix = "\n") ?: "")
        if (!Sources.allowed(ctx, sbn.packageName)) return
        val s = Detector.find(text, sbn.packageName)
            ?.copy(title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty(), key = sbn.key) ?: return
        Sources.seen(ctx, sbn.packageName)
        sbn.notification.contentIntent?.let { Suggestions.origins.putIfAbsent(s.number, it) }
        if (Suggestions.offer(s)) notifySuggestion(ctx, s)
    }

    private fun notifySuggestion(ctx: Context, s: Suggestion) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        Notif.channel(ctx)
        val open = PendingIntent.getActivity(
            ctx, s.number.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_SUGGEST, s.number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Numéro au format partagé (ex. ZU…FR : Chronopost ou La Poste) et transporteur non cité : on ne devine pas
        val possible = Carrier.detect(s.number).filter { it != Carrier.OTHER }
        val who = s.carrier?.label ?: possible.singleOrNull()?.label ?: possible.joinToString(" ou ") { it.label }.ifEmpty { "Transporteur à confirmer" }
        val n = NotificationCompat.Builder(ctx, Notif.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Colis repéré : ${s.number}")
            .setContentText("$who · vu dans ${Suggestions.appName(ctx, s.source)} — touche pour l'ajouter")
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(s.number.hashCode(), n) }
    }

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }

    companion object {
        const val EXTRA_SUGGEST = "suggest"
        @Volatile var instance: NotifWatcher? = null
    }
}
