package com.koala.colis

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object Sync {
    /** Colis suivis automatiquement : ni livrés, ni archivés, ni trop vieux. */
    fun active(list: List<Parcel>) = list.filter { !it.archived && !it.done && System.currentTimeMillis() - it.created < 60L * 86_400_000 }

    /** Actualise un colis. Renvoie true si quelque chose a changé. */
    suspend fun refresh(ctx: Context, id: String, notify: Boolean): Boolean {
        val p = Store.get(id) ?: return false
        val r = runCatching { Tracker.fetch(ctx, p) }
        val now = System.currentTimeMillis()
        r.onFailure { e ->
            Store.update(id) { it.copy(lastCheck = now, lastError = "Page injoignable (${e.message ?: "réseau"})") }
            return false
        }
        val res = r.getOrThrow()
        if (res.events.isEmpty() && res.status == St.UNKNOWN) {
            Store.update(id) {
                // Sans historique, un ancien statut deviné n'a plus de raison d'être affiché
                // Amazon : d'anciennes étapes ont pu être prises sur une autre commande (avant 1.16.1) : on repart de zéro
                val q = if (it.events.isEmpty() || it.carrier == Carrier.AMAZON) it.copy(status = St.UNKNOWN, events = emptyList(), eta = 0) else it
                q.copy(lastCheck = now, lastError = when (res.source) {
                    "introuvable" -> notFoundMsg(it)
                    "bloque" -> "${it.carrier.label} bloque la lecture automatique (protection anti-robots). Touche « Page web » pour voir le suivi."
                    "connexion" -> "Amazon te demande de te connecter : menu ⋮ → « Connecter Amazon »."
                    else -> "Suivi introuvable sur la page officielle"
                })
            }
            return false
        }
        val old = Store.get(id) ?: return false
        val events = res.events.ifEmpty { old.events }
        val changed = res.status != old.status || events.firstOrNull() != old.events.firstOrNull()
        Store.update(id) { it.copy(status = res.status, events = events, lastCheck = now, lastError = null, eta = res.eta) }
        if (changed && notify && old.lastCheck > 0) Notif.show(ctx, Store.get(id) ?: return true)
        return changed
    }

    suspend fun refreshAll(ctx: Context, notify: Boolean, onEach: (String, Boolean) -> Unit = { _, _ -> }) {
        // 3 colis lus en même temps au lieu d'un par un
        val gate = Semaphore(3)
        coroutineScope {
            active(Store.state.value).forEach { p ->
                launch {
                    gate.withPermit {
                        onEach(p.id, true)
                        runCatching { refresh(ctx, p.id, notify) }
                        onEach(p.id, false)
                    }
                }
            }
        }
    }

    /** Colis livrés depuis plus de 7 jours : rangés dans les archives (toujours consultables). */
    fun autoArchive(now: Long = System.currentTimeMillis()): Int {
        val old = Store.state.value
        val due = old.filter { it.done && !it.archived && now - it.lastTime > 7L * 86_400_000 }.map { it.id }.toSet()
        if (due.isNotEmpty()) Store.setAll(old.map { if (it.id in due) it.copy(archived = true) else it })
        return due.size
    }

    fun notFoundMsg(p: Parcel) = "Le transporteur ne connaît pas encore ce colis : vérifie le numéro" +
        (if (p.carrier.needsCp) " et le code postal" else "") + ". Normal juste après la création du bordereau."

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        Sync.refreshAll(applicationContext, notify = true)
        runCatching { Sync.autoArchive() }
        runCatching { Pickup.remind(applicationContext) }
        return Result.success()
    }
}

object Notif {
    const val CHANNEL = "statut"
    const val EXTRA = "parcel"

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Changements de statut", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    fun show(ctx: Context, p: Parcel) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channel(ctx)
        val open = PendingIntent.getActivity(
            ctx, p.id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val last = p.events.firstOrNull()?.label
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("${p.title} · ${p.status.label}")
            .setContentText(last ?: p.carrier.label)
            .setStyle(NotificationCompat.BigTextStyle().bigText(last ?: p.carrier.label))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(p.id.hashCode(), n) }
    }
}
