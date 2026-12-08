package com.koala.colis

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Sauvegarde / restauration de tous les colis dans un fichier (Téléphone, Google Drive…). */
object Backup {
    fun fileName() = "Koalacolis_sauvegarde_" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.FRENCH).format(java.util.Date()) + ".json"

    fun export(): String = JSONObject()
        .put("app", "koalacolis").put("version", BuildConfig.VERSION_NAME).put("date", System.currentTimeMillis())
        .put("colis", JSONArray(Store.encode(Store.state.value)))
        .toString(1)

    fun write(ctx: Context, uri: Uri): Int {
        val list = Store.state.value
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(export().toByteArray()) }
        return list.size
    }

    /** Ajoute les colis du fichier qui ne sont pas déjà là (même identifiant ou même numéro) : rien n'est écrasé. */
    fun merge(json: String): Int {
        val o = JSONObject(json)
        require(o.optString("app") == "koalacolis") { "Ce fichier n'est pas une sauvegarde Koalacolis" }
        val incoming = Store.decode(o.getJSONArray("colis").toString())
        val cur = Store.state.value
        val add = incoming.filter { n -> cur.none { it.id == n.id || it.number == n.number } }
        if (add.isNotEmpty()) Store.setAll(cur + add)
        return add.size
    }

    fun read(ctx: Context, uri: Uri): Int =
        merge(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) })
}
