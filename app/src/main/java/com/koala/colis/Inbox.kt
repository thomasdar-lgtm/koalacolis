package com.koala.colis

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf

/** Envois transmis par KoaLabel au moment de la conversion du bordereau : ajoutés sans rien ouvrir. */
object Inbox {
    const val ACTION = "com.koala.colis.AJOUT_ENVOI"

    /** Ajoute l'envoi, ou complète celui qui existe déjà (code postal, nom). Renvoie l'identifiant. */
    fun addOutgoing(ctx: Context, rawNumber: String, carrierName: String?, cp: String?, name: String?): String? {
        Store.init(ctx); Suggestions.init(ctx)
        val num = Carrier.clean(rawNumber)
        if (num.length < 6) return null
        val c = carrierName?.let { n -> Carrier.entries.firstOrNull { it.name.equals(n, true) } } ?: Carrier.detect(num).firstOrNull() ?: Carrier.OTHER
        val postcode = cp?.trim().orEmpty()
        val nom = name?.trim().orEmpty()
        val existing = Store.state.value.firstOrNull { it.number == num }
        val id = if (existing != null) {
            Store.update(existing.id) { p ->
                p.copy(
                    postcode = p.postcode.ifBlank { postcode },
                    name = p.name.ifBlank { nom },
                    outgoing = true,
                    archived = false,
                )
            }
            existing.id
        } else {
            val p = Parcel(number = num, carrier = c, name = nom, outgoing = true, postcode = postcode)
            Store.add(p); p.id
        }
        // La notification Vinted du même colis n'a plus lieu d'être proposée
        Suggestions.remove(num, forget = false)
        return id
    }
}

class KoalabelReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Inbox.ACTION) return
        val id = Inbox.addOutgoing(
            ctx, intent.getStringExtra("n") ?: return, intent.getStringExtra("transporteur"),
            intent.getStringExtra("cp"), intent.getStringExtra("nom"),
        ) ?: return
        runCatching {
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<RefreshOneWorker>().setInputData(workDataOf("id" to id)).build())
        }
    }
}

class RefreshOneWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        inputData.getString("id")?.let { Sync.refresh(applicationContext, it, notify = false) }
        return Result.success()
    }
}
