package com.koala.colis

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/** Avancement des colis à recevoir, lu par Koalanotes sur ce téléphone. Lecture seule : rien n'est envoyé en ligne. */
object Suivi {
    val URI: Uri = Uri.parse("content://com.koala.colis.suivi/colis")
    private val COLS = arrayOf("id", "ref", "nom", "transporteur", "statut", "libelle", "eta", "archive")

    /** Seule Koalanotes peut lire les colis ; `pkg` est vérifié par Android. */
    fun allowed(pkg: String?) = pkg == "com.koala.koalanotes"

    /** Ni numéro de suivi, ni code postal, ni colis envoyés. */
    fun cursor(list: List<Parcel>): Cursor = MatrixCursor(COLS).apply {
        list.filter { !it.outgoing }.forEach { p ->
            addRow(arrayOf<Any>(p.id, p.ref, p.name, p.carrier.label, p.status.name, p.status.label, p.eta, if (p.archived) 1 else 0))
        }
    }

    fun changed(ctx: Context) { runCatching { ctx.contentResolver.notifyChange(URI, null) } }
}

class SuiviProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        if (!Suivi.allowed(callingPackage)) throw SecurityException("Accès réservé à Koalanotes")
        Store.init(context!!.applicationContext)
        return Suivi.cursor(Store.state.value).also { it.setNotificationUri(context!!.contentResolver, Suivi.URI) }
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
