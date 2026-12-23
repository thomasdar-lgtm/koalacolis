package com.koala.colis

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

/**
 * Envois transmis par KoaLabel avec accusé de réception : KoaLabel appelle `call("ajout")` et attend la réponse.
 * Contrairement à la diffusion (KoalabelReceiver), Android démarre Koalacolis même s'il est en veille,
 * et KoaLabel sait si l'envoi est bien arrivé.
 */
class EnvoiProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (callingPackage != "com.koala.label") throw SecurityException("Réservé à KoaLabel")
        if (method != "ajout" || extras == null) return null
        val ctx = context!!.applicationContext
        val id = Inbox.addOutgoing(
            ctx, extras.getString("n") ?: return null, extras.getString("transporteur"),
            extras.getString("cp"), extras.getString("nom"),
        ) ?: return null
        runCatching {
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<RefreshOneWorker>().setInputData(workDataOf("id" to id)).build())
        }
        return Bundle().apply { putString("id", id) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
