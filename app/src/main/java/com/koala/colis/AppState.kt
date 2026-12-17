package com.koala.colis

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

sealed class Screen {
    data object Home : Screen()
    data class Detail(val id: String) : Screen()
    data class Edit(val draft: Draft) : Screen()
    data class Web(val id: String) : Screen()
    data object AmazonLogin : Screen()
    data object Settings : Screen()
}

/** Formulaire d'ajout ou de modification. */
data class Draft(
    val id: String? = null,
    val number: String = "",
    val name: String = "",
    val outgoing: Boolean = false,
    val carrier: Carrier? = null,
    val postcode: String = "",
    /** Élément de Koalanotes à relier. */
    val ref: String = "",
) {
    /** Transporteur retenu : choisi à la main, sinon le plus probable. */
    val chosen get() = carrier ?: Carrier.detect(number).firstOrNull() ?: Carrier.OTHER
}

class AppState(private val ctx: Context, private val scope: CoroutineScope) {
    init { Store.init(ctx); Suggestions.init(ctx); runCatching { Sync.autoArchive() } }

    var screen by mutableStateOf<Screen>(Screen.Home)
    var tab by mutableStateOf(0)
    /** Archives visibles dans la liste (réglage, pas enregistré). */
    var showArchived by mutableStateOf(false)
    val busy = mutableStateListOf<String>()
    var refreshingAll by mutableStateOf(false)
    val upd = UpdateState()
    var detectHint by mutableStateOf(!prefs.getBoolean("hideDetect", false))

    fun hideDetectHint() { detectHint = false; prefs.edit().putBoolean("hideDetect", true).apply() }

    fun msg(s: String) = toast(ctx, s)

    fun open(id: String) { screen = Screen.Detail(id) }

    fun newParcel() { screen = Screen.Edit(Draft(outgoing = tab == 1, postcode = cpFor(tab == 1))) }

    fun edit(p: Parcel) { screen = Screen.Edit(Draft(p.id, p.number, p.name, p.outgoing, p.carrier, p.postcode)) }

    private val prefs get() = ctx.getSharedPreferences("koalacolis", Context.MODE_PRIVATE)
    /**
     * TON code postal (colis à recevoir). Réglage dédié depuis 1.14.6 : l'ancien « dernier code saisi »
     * pouvait être celui d'un acheteur (ex. 24600) et se retrouver sur tes propres colis.
     */
    fun lastPostcode(): String = prefs.getString("moncp", "") ?: ""
    var myCp by mutableStateOf(lastPostcode())
    fun saveMyCp(v: String) { myCp = v.trim(); prefs.edit().putString("moncp", myCp).apply() }

    /** Code postal proposé : le tien pour un colis à recevoir ; jamais pour un envoi (celui de l'acheteur, à saisir). */
    fun cpFor(outgoing: Boolean, given: String = ""): String = if (outgoing) given else given.ifEmpty { lastPostcode() }

    fun save(d: Draft) {
        val num = Carrier.clean(d.number)
        if (num.length < 6) { msg("Numéro de suivi trop court"); return }
        val c = d.chosen
        // Codes postaux étrangers acceptés : Belgique/Luxembourg 4 chiffres, Pays-Bas « 1234 AB », Portugal « 1234-567 »…
        val cpOk = d.postcode.trim().let { it.length in 3..10 && it.count(Char::isLetterOrDigit) >= 3 }
        if (c.needsCp && !cpOk) { msg("${c.label} demande le code postal du destinataire"); return }
        // Premier colis à recevoir saisi : son code postal devient le tien (si tu ne l'as pas encore réglé)
        if (c.needsCp && !d.outgoing && d.postcode.trim().length == 5 && myCp.isEmpty()) saveMyCp(d.postcode)
        val id = if (d.id == null) {
            Store.state.value.firstOrNull { it.number == num && !it.archived }?.let { deja ->
                // Demandé depuis Koalanotes : on relie le colis déjà suivi
                if (d.ref.isNotEmpty() && !deja.outgoing) { Store.update(deja.id) { it.copy(ref = d.ref) }; msg("Colis déjà suivi : relié à ta note"); screen = Screen.Detail(deja.id) }
                else msg("Ce colis est déjà suivi")
                return
            }
            val p = Parcel(number = num, carrier = c, name = d.name.trim(), outgoing = d.outgoing, postcode = d.postcode.trim(), ref = d.ref)
            Store.add(p); p.id
        } else {
            val old = Store.get(d.id)
            val reset = old != null && (old.number != num || old.carrier != c || old.postcode != d.postcode.trim())
            Store.update(d.id) {
                val q = it.copy(number = num, carrier = c, name = d.name.trim(), outgoing = d.outgoing, postcode = d.postcode.trim())
                if (reset) q.copy(status = St.UNKNOWN, events = emptyList(), lastCheck = 0, lastError = null) else q
            }
            d.id
        }
        Suggestions.remove(num, forget = false)
        tab = if (d.outgoing) 1 else 0
        screen = Screen.Detail(id)
        refresh(id)
    }

    fun addSuggestion(s: Suggestion, name: String = Summary.name(s)) {
        screen = Screen.Edit(Draft(number = s.number, name = name, carrier = s.carrier, outgoing = s.outgoing, postcode = cpFor(s.outgoing, s.postcode)))
    }

    fun refresh(id: String) {
        if (id in busy) return
        busy += id
        scope.launch {
            val changed = runCatching { Sync.refresh(ctx, id, notify = false) }.getOrDefault(false)
            busy -= id
            val p = Store.get(id)
            if (p?.lastError != null && screen == Screen.Detail(id)) msg(p.lastError)
            else if (!changed && p != null && screen == Screen.Detail(id)) msg("Pas de nouveauté")
        }
    }

    fun refreshAll() {
        if (refreshingAll) return
        val todo = Sync.active(Store.state.value)
        if (todo.isEmpty()) { msg("Aucun colis en cours à actualiser"); return }
        refreshingAll = true
        scope.launch {
            runCatching { Sync.refreshAll(ctx, notify = false) { id, on -> if (on) busy.add(id) else busy.remove(id); Unit } }
            refreshingAll = false
        }
    }

    /** Derniers colis archivés depuis la liste, pour « Annuler ». */
    var undo by mutableStateOf<List<String>>(emptyList())

    fun quickArchive(ids: List<String>) {
        if (ids.isEmpty()) return
        val set = ids.toSet()
        Store.setAll(Store.state.value.map { if (it.id in set) it.copy(archived = true) else it })
        undo = ids
    }

    fun undoArchive() {
        val set = undo.toSet()
        Store.setAll(Store.state.value.map { if (it.id in set) it.copy(archived = false) else it })
        undo = emptyList()
    }

    fun archive(p: Parcel, on: Boolean) {
        Store.update(p.id) { it.copy(archived = on) }
        msg(if (on) "Colis archivé" else "Colis remis dans la liste")
        screen = Screen.Home
    }

    fun delete(p: Parcel) {
        Store.remove(p.id)
        screen = Screen.Home
        msg("Colis supprimé")
    }

    fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(Notif.EXTRA)?.let { id -> if (Store.get(id) != null) { screen = Screen.Detail(id); return } }
        intent.getStringExtra(NotifWatcher.EXTRA_SUGGEST)?.let { n ->
            // Toujours le colis de la notification : proposé, déjà suivi (ajouté entre-temps), ou formulaire prérempli
            Suggestions.state.value.firstOrNull { it.number == n }?.let { addSuggestion(it); return }
            Store.state.value.firstOrNull { it.number == n }?.let { screen = Screen.Detail(it.id); return }
            screen = Screen.Edit(Draft(number = n, outgoing = false, postcode = cpFor(false)))
            return
        }
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data?.scheme == "koalacolis") {
            data.getQueryParameter("id")?.let { id -> screen = if (Store.get(id) != null) Screen.Detail(id) else Screen.Home; return }
            val num = Carrier.clean(data.getQueryParameter("n") ?: "")
            if (num.isNotEmpty()) Store.state.value.firstOrNull { it.number == num }?.let { screen = Screen.Detail(it.id); return }
            screen = Screen.Edit(Draft(
                number = num, name = data.getQueryParameter("nom") ?: "",
                outgoing = data.getQueryParameter("envoi") != "0",
                carrier = data.getQueryParameter("transporteur")?.let { t -> Carrier.entries.firstOrNull { it.name.equals(t, true) } },
                postcode = cpFor(data.getQueryParameter("envoi") != "0", data.getQueryParameter("cp") ?: ""),
                ref = data.getQueryParameter("ref") ?: "",
            ))
            return
        }
        if (intent.action == Intent.ACTION_SEND) {
            val text = listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT)).joinToString("\n")
            val g = ShareParser.parse(text)
            if (g == null) { msg("Aucun numéro de suivi trouvé dans ce partage"); return }
            Store.state.value.firstOrNull { it.number == g.number }?.let { screen = Screen.Detail(it.id); return }
            screen = Screen.Edit(Draft(number = g.number, carrier = g.carrier, outgoing = tab == 1, postcode = cpFor(tab == 1, g.postcode)))
        }
    }
}
