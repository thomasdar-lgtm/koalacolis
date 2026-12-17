package com.koala.colis

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Étape du colis. `step` sert à la barre de progression (0 à 4). */
enum class St(val label: String, val step: Int, val color: Color) {
    UNKNOWN("En attente d'infos", 0, Muted),
    INFO("Annoncé", 0, Violet),
    TAKEN("Pris en charge", 1, Blue),
    TRANSIT("En transit", 2, Blue),
    OUT("En cours de livraison", 3, Orange),
    PICKUP("Disponible en point relais", 3, Yellow),
    DELIVERED("Livré", 4, Green),
    ISSUE("Incident", 2, Red),
}

data class Ev(val t: Long, val label: String, val place: String = "")

data class Parcel(
    val id: String = UUID.randomUUID().toString(),
    val number: String,
    val carrier: Carrier,
    val name: String,
    val outgoing: Boolean,
    val postcode: String = "",
    val created: Long = System.currentTimeMillis(),
    val status: St = St.UNKNOWN,
    val events: List<Ev> = emptyList(),
    val lastCheck: Long = 0,
    val lastError: String? = null,
    val archived: Boolean = false,
    /** Livraison prévue annoncée par le transporteur (0 = inconnue). */
    val eta: Long = 0,
    /** Élément de Koalanotes à l'origine de ce colis (vide sinon). */
    val ref: String = "",
) {
    val title get() = name.ifBlank { carrier.label }
    val done get() = status == St.DELIVERED
    /** Date de la dernière nouvelle : dernier événement, sinon création. */
    val lastTime get() = events.firstOrNull()?.t ?: created
    val url get() = carrier.url(number, postcode)
}

object Store {
    private var file: File? = null
    private var appCtx: Context? = null
    private val _state = MutableStateFlow<List<Parcel>>(emptyList())
    val state: StateFlow<List<Parcel>> = _state

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val f = File(ctx.filesDir, "colis.json")
        file = f
        appCtx = ctx.applicationContext
        _state.value = runCatching { decode(f.readText()) }.getOrDefault(emptyList())
    }

    fun get(id: String) = _state.value.firstOrNull { it.id == id }

    @Synchronized
    fun add(p: Parcel) { save(listOf(p) + _state.value) }

    @Synchronized
    fun update(id: String, f: (Parcel) -> Parcel) { save(_state.value.map { if (it.id == id) f(it) else it }) }

    @Synchronized
    fun setAll(list: List<Parcel>) { save(list) }

    @Synchronized
    fun remove(id: String) { save(_state.value.filterNot { it.id == id }) }

    private fun save(list: List<Parcel>) {
        _state.value = list
        val f = file ?: return
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(encode(list))
        tmp.renameTo(f)
        appCtx?.let { c -> runCatching { ParcelWidget.updateAll(c) }; Suivi.changed(c) }
    }

    fun encode(list: List<Parcel>): String = JSONArray().apply {
        list.forEach { p ->
            put(JSONObject().apply {
                put("id", p.id); put("number", p.number); put("carrier", p.carrier.name); put("name", p.name)
                put("outgoing", p.outgoing); put("postcode", p.postcode); put("created", p.created)
                put("status", p.status.name); put("lastCheck", p.lastCheck); put("lastError", p.lastError ?: "")
                put("archived", p.archived); put("eta", p.eta); put("ref", p.ref)
                put("events", JSONArray().apply {
                    p.events.forEach { e -> put(JSONObject().put("t", e.t).put("label", e.label).put("place", e.place)) }
                })
            })
        }
    }.toString()

    fun decode(s: String): List<Parcel> {
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ev = o.optJSONArray("events") ?: JSONArray()
            Parcel(
                id = o.getString("id"), number = o.getString("number"),
                carrier = runCatching { Carrier.valueOf(o.getString("carrier")) }.getOrDefault(Carrier.OTHER),
                name = o.optString("name"), outgoing = o.optBoolean("outgoing"), postcode = o.optString("postcode"),
                created = o.optLong("created"),
                status = runCatching { St.valueOf(o.getString("status")) }.getOrDefault(St.UNKNOWN),
                events = (0 until ev.length()).map { j ->
                    val e = ev.getJSONObject(j); Ev(e.getLong("t"), e.getString("label"), e.optString("place"))
                },
                lastCheck = o.optLong("lastCheck"), lastError = o.optString("lastError").ifBlank { null },
                archived = o.optBoolean("archived"), eta = o.optLong("eta"), ref = o.optString("ref"),
            )
        }
    }
}
