package com.koala.colis

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone

/**
 * Lecture du suivi à partir de ce que la page officielle a chargé :
 * 1. les réponses JSON (la plupart des sites de suivi chargent l'historique ainsi) ;
 * 2. à défaut, le texte visible de la page.
 * Aucune règle propre à un transporteur : ça résiste mieux aux changements de site.
 */
object Extract {
    data class Result(val status: St, val events: List<Ev>, val source: String, val eta: Long = 0)

    private val paris: TimeZone = TimeZone.getTimeZone("Europe/Paris")

    /**
     * strict : la page doit citer le numéro pour qu'on lise son texte. Pour Amazon, une page « Vos commandes »
     * liste TOUTES les commandes : sans ce garde-fou, on y prenait le statut et la date d'un autre article.
     */
    fun run(jsons: List<String>, text: String, number: String, tables: String = "", strict: Boolean = false): Result {
        if (strict && !Carrier.clean(text + tables).contains(Carrier.clean(number)) && jsons.none { Carrier.clean(it).contains(Carrier.clean(number)) }) {
            return Result(St.UNKNOWN, emptyList(), when { loginPage(text) -> "connexion"; blocked(text) -> "bloque"; else -> "aucune" })
        }
        val r = core(jsons, text, number, tables)
        return if (r.status == St.DELIVERED) r else r.copy(eta = eta(jsons, text, number) ?: 0)
    }

    // ---------- Date de livraison prévue ----------

    private val etaText = Regex("(livraison|livre|arrivee|remise) (estimee|prevue|attendue)|date (estimee|prevue) de livraison|sera livre|estimated delivery|scheduled delivery|expected delivery|livraison (le|entre|a partir)")
    private val etaKey = Regex("estimat|expected|scheduled|planned|prevue|previsionnel|eta$|deliverydate|delivery_date|promise", RegexOption.IGNORE_CASE)

    /** Date de livraison annoncée par le transporteur (jamais une date passée). */
    fun eta(jsons: List<String>, text: String, number: String): Long? {
        val min = System.currentTimeMillis() - 36L * 3_600_000
        val ls = lines(text)
        for (i in ls.indices) {
            if (ls[i].length > 160 || !etaText.containsMatchIn(norm(ls[i]))) continue
            for (j in i..minOf(i + 2, ls.lastIndex)) parseDate(ls[j])?.takeIf { it >= min }?.let { return it }
        }
        val num = Carrier.clean(number)
        for (raw in jsons) {
            if (num.length >= 6 && !Carrier.clean(raw).contains(num)) continue
            val root = runCatching { if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw) }.getOrNull() ?: continue
            etaJson(root, 0, min)?.let { return it }
        }
        return null
    }

    private fun etaJson(v: Any?, d: Int, min: Long): Long? {
        if (d > 10) return null
        when (v) {
            is JSONObject -> for (k in v.keys()) {
                val x = v.opt(k)
                if (etaKey.containsMatchIn(k) && (x is String || x is Number)) {
                    val t = if (x is Number) epoch(x) else parseDate(x.toString())
                    if (t != null && t >= min) return t
                }
                etaJson(x, d + 1, min)?.let { return it }
            }
            is JSONArray -> for (i in 0 until v.length()) etaJson(v.opt(i), d + 1, min)?.let { return it }
        }
        return null
    }

    private fun core(jsons: List<String>, text: String, number: String, tables: String): Result {
        val fromJson = bestJsonEvents(jsons, number)
        if (fromJson.isNotEmpty()) return Result(statusOfEvents(fromJson), fromJson, "json")
        // Historique en tableau : lignes de la page (même repliées) ou HTML glissé dans une réponse JSON
        val fromTable = tableEvents(tables + "\n" + htmlRows(jsons, number))
        if (fromTable.isNotEmpty()) return Result(statusOfEvents(fromTable), fromTable, "tableau")
        val fromText = textEvents(text)
        if (fromText.isNotEmpty()) return Result(statusOfEvents(fromText), fromText, "texte")
        if (loginPage(text)) return Result(St.UNKNOWN, emptyList(), "connexion")
        if (blocked(text)) return Result(St.UNKNOWN, emptyList(), "bloque")
        if (notFound(jsons, text)) return Result(St.UNKNOWN, emptyList(), "introuvable")
        val st = statusFromText(text, number)
        return Result(st ?: St.UNKNOWN, emptyList(), if (st != null) "texte" else "aucune")
    }

    private val notFoundRe = Regex(
        "il n existe pas de colis|aucun colis|n avons identifie aucun|introuvable|numero (de suivi |de colis )?(saisi )?(est )?(incorrect|invalide|n est pas valide)|" +
            "ne sommes pas en mesure de fournir les informations de suivi|no (shipment|package|parcel|information) found|not found|could not (be )?(found|located)"
    )

    private val blockedRe = Regex("verification de securite en cours|performances et securite par cloudflare|checking (if the site connection is secure|your browser)|just a moment|verify you are human|verifiez que vous etes humain|saisissez les caracteres que vous voyez|type the characters you see")

    private val loginRe = Regex("^(identifiez-vous|s identifier|connexion|sign in)$|adresse e-mail ou numero de (telephone )?portable|e-mail ou numero de telephone mobile|saisissez votre mot de passe")

    /** Page de connexion à la place du suivi (Amazon déconnecté) */
    fun loginPage(text: String): Boolean = lines(text).take(40).count { it.length <= 80 && loginRe.containsMatchIn(norm(it).trim()) } >= 1 &&
        !lines(text).any { norm(it).contains("details de la commande") }

    /** Page anti-robots (Cloudflare…) à la place du suivi : on ne la contourne pas. */
    fun blocked(text: String): Boolean = lines(text).take(30).any { it.length <= 200 && blockedRe.containsMatchIn(norm(it)) }

    /** Le transporteur dit ne pas connaître ce numéro (réponse courte ou phrase de la page). */
    fun notFound(jsons: List<String>, text: String): Boolean =
        jsons.any { it.length < 3000 && notFoundRe.containsMatchIn(norm(it)) } ||
            lines(text).any { it.length <= 200 && notFoundRe.containsMatchIn(norm(it)) }

    // ---------- Tableaux ----------

    private const val SEP = " ¦ "

    /** Lignes « cellule ¦ cellule » tirées du HTML contenu dans les réponses JSON qui citent le numéro. */
    fun htmlRows(jsons: List<String>, number: String): String {
        val num = Carrier.clean(number)
        val out = StringBuilder()
        for (raw in jsons) {
            if (!raw.contains("<tr", true) || (num.length >= 6 && !Carrier.clean(raw).contains(num))) continue
            val root = runCatching { if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw) }.getOrNull() ?: continue
            val htmls = mutableListOf<String>()
            fun walkS(v: Any?, d: Int) {
                if (d > 10) return
                when (v) {
                    is JSONObject -> v.keys().forEach { walkS(v.opt(it), d + 1) }
                    is JSONArray -> for (i in 0 until v.length()) walkS(v.opt(i), d + 1)
                    is String -> if (v.contains("<tr", true)) htmls += v
                }
            }
            walkS(root, 0)
            for (h in htmls) {
                Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(h).forEach { tr ->
                    val cells = Regex("(?is)<t[dh][^>]*>(.*?)</t[dh]>").findAll(tr.groupValues[1]).map { c ->
                        c.groupValues[1].replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), " ")
                            .lines().map { tidy(it) }.filter { it.isNotEmpty() }.joinToString(SEP)
                    }.filter { it.isNotEmpty() }.toList()
                    if (cells.isNotEmpty()) out.append(cells.joinToString(SEP)).append('\n')
                }
            }
        }
        return out.toString()
    }

    private val hourOnly = Regex("^(\\d{1,2})\\s*[h:]\\s*(\\d{2})$")

    /** Une ligne de tableau = un événement si elle a une date et un libellé qui parle du colis. */
    fun tableEvents(rows: String): List<Ev> {
        val out = mutableListOf<Ev>()
        for (row in rows.lines()) {
            val parts = row.split("¦").map { tidy(it) }.filter { it.isNotEmpty() }
            if (parts.size < 2) continue
            val di = parts.indexOfFirst { parseDate(it) != null }
            if (di < 0) continue
            var t = parseDate(parts[di])!!
            val rest = parts.filterIndexed { i, _ -> i != di }.toMutableList()
            // Heure dans une cellule à part (« 08:36 »)
            rest.firstOrNull { hourOnly.matches(it) }?.let { hp ->
                val m = hourOnly.find(hp)!!
                val c = Calendar.getInstance(paris).apply { timeInMillis = t }
                if (c.get(Calendar.HOUR_OF_DAY) == 0 && c.get(Calendar.MINUTE) == 0) {
                    c.set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt()); c.set(Calendar.MINUTE, m.groupValues[2].toInt()); t = c.timeInMillis
                }
                rest.remove(hp)
            }
            val textual = rest.filter { it.count { ch -> ch.isLetter() } >= 3 && !isDateLike(it) }
            val label = textual.firstOrNull { statusOf(it) != null } ?: continue
            val place = textual.firstOrNull { it != label && it.length <= 50 && statusOf(it) == null } ?: ""
            out += Ev(t, label, place)
        }
        return out.distinctBy { it.t to it.label }.sortedByDescending { it.t }
    }

    // ---------- Statut ----------

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[’'`]"), " ").replace(Regex("\\s+"), " ")

    private fun re(vararg alts: String) = Regex("(?<![a-z])(" + alts.joinToString("|") + ")")

    private val future = re("sera ", "seront ", "prevu", "devrait", "estim", "prochain", "a partir de", "attendu", "va etre")
    /** Titre suivi d'une date (« Colis livré le ») : résumé de la page, pas une étape. */
    private val unfinished = Regex("(?<![a-z])(le|du|au|depuis|entre|prevue|estimee)\\s*:?$")
    private val codeOnly = Regex("^[A-Z0-9_-]{1,6}$")

    private val rules: List<Pair<St, Regex>> = listOf(
        // Tournures trompeuses à traiter avant les règles générales (GLS)
        St.INFO to re("bientot disponible sur (notre|le) reseau", "disponible sur notre reseau"),
        // Colis Privé : « Votre colis va être prochainement déposé en Point Relais » = le livreur l'y apporte
        St.OUT to re("(va etre|sera) (prochainement )?depose en (point )?relais"),
        St.DELIVERED to re("vous a ete remis", "livraison en lieu sur", "livre en lieu sur", "depose a l endroit demande", "deposee? en lieu sur"),
        St.ISSUE to re(
            "n a pas pu etre (livre|distribue|remis)", "pas pu (vous )?livrer", "tente de (vous )?livrer", "pas pu etre (livre|distribue)", "non (livre|distribue)", "echec",
            "incident", "anomalie", "retour(ne)? (a|vers) l expediteur", "en retour", "refuse", "adresse (incomplete|incorrecte|erronee)",
            "endommage", "avis de passage", "destinataire absent", "bloque", "retenu", "perdu", "delivery attempt", "exception",
        ),
        St.OUT to re(
            "en cours de livraison", "en livraison", "out for delivery", "livre aujourd", "livraison aujourd", "en tournee",
            "en cours de distribution", "chez (le|votre) (livreur|facteur)", "confie au (livreur|facteur)", "pris en charge par (le|votre) livreur",
            "vehicule .{0,20}pour (la )?livraison", "on fedex vehicle for delivery",
        ),
        St.PICKUP to re(
            "disponible (en|au|dans|pour|a la|a votre)", "vous attend", "pret a etre retire", "a retirer", "en attente de retrait", "attend en point",
            "mis a disposition", "pret pour (l )?enlevement", "available for pick ?up", "ready for pick ?up", "disponible", "retrait possible",
        ),
        St.DELIVERED to re(
            "livree?s?(?![a-z])", "distribuee?s?(?![a-z])", "remis au destinataire", "(a ete|colis) recupere", "recupere par (le|son|votre) destinataire", "a ete retire", "colis retire",
            "retire par", "delivered", "remis en main propre", "livraison effectuee", "remis a (son|votre) destinataire",
        ),
        St.INFO to re(
            "annonce", "en preparation", "(en cours de )?preparation", "chez l expediteur", "etiquette", "attente de prise en charge", "en attente du colis", "attente d(e|u) depot",
            "informations? (recue|transmise)", "creee?(?![a-z])", "enregistree?(?![a-z])", "label created", "pre-?advice",
            "pret a etre expedie", "shipping information", "pret pour ups", "envoi pret", "attend (le|votre) colis",
            "n a pas encore (recu|ete remis|ete pris)", "pas encore recu", "manifest", "informations? de facturation", "billing information",
            "order received", "ready for ups",
        ),
        St.TAKEN to re("remis a (chronopost|la poste|colissimo|mondial relay|dpd|gls|ups|dhl|colis prive)", "pris en charge", "prise en charge", "deposee?(?![a-z])", "collecte", "remis au transporteur", "picked up", "enleve", "accepted"),
        St.TRANSIT to re(
            "transit", "achemin", "en cours", "plate-?forme", "centre de tri", "agence", "hub", "triee?(?![a-z])", "depart", "arrivee?(?![a-z])",
            "expedie", "sorti", "traitement", "bureau .{0,15}local", "local fedex office", "en route", "on its way", "in transit", "departed", "arrived", "processed", "douane",
        ),
    )

    /** Étape décrite par un libellé, ou null si le libellé ne parle pas du colis. */
    fun statusOf(label: String): St? {
        val s = norm(label)
        for ((st, r) in rules) {
            if (!r.containsMatchIn(s)) continue
            // « sera livré demain », « disponible à partir de… » : ce n'est pas encore fait
            if ((st == St.DELIVERED || st == St.PICKUP || st == St.TAKEN) && future.containsMatchIn(s)) return St.TRANSIT
            return st
        }
        return null
    }

    fun statusOfEvents(ev: List<Ev>): St {
        ev.take(3).forEach { e -> statusOf(e.label)?.let { return it } }
        // Libellé non reconnu : un seul événement = juste annoncé ; plusieurs = le colis bouge
        return when (ev.size) { 0 -> St.UNKNOWN; 1 -> St.INFO; else -> St.TRANSIT }
    }

    // ---------- JSON ----------

    private val dateKey = Regex("date|time|heure|horodat|timestamp|when|jour|moment", RegexOption.IGNORE_CASE)
    private val hourKey = Regex("^(heure|hour|time|hh)", RegexOption.IGNORE_CASE)
    private val labelKey = Regex("label|libel|lib|desc|status|statut|message|event|evenement|evt|text|title|titre|state|etat|comment|detail|info|name|activit|scan", RegexOption.IGNORE_CASE)
    private val placeKey = Regex("lieu|location|city|ville|site|place|localit|town|agence|depot|country|pays|address|adresse", RegexOption.IGNORE_CASE)
    private val letters = Regex("[A-Za-zÀ-ÿ]{3,}")

    fun bestJsonEvents(jsons: List<String>, number: String): List<Ev> {
        val num = Carrier.clean(number)
        var best: List<Ev> = emptyList()
        var bestScore = 0
        for (raw in jsons) {
            val root = runCatching { if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw) }.getOrNull() ?: continue
            val mentions = num.length >= 6 && Carrier.clean(raw).contains(num)
            val found = mutableListOf<List<Ev>>()
            walk(root, 0, found)
            for (evs in found) {
                val distinct = evs.map { it.label }.distinct().size
                val known = evs.count { statusOf(it.label) != null }
                val score = evs.size * 10 + distinct * 2 + known * 5 + (if (mentions) 60 else 0)
                // Un seul événement sans lien avec le numéro : trop douteux
                if (evs.size < 2 && !mentions) continue
                // Libellés qui ne sont que des codes internes (GLS : « LIV », « TRV »…) : le texte de la page est plus parlant
                if (evs.count { codeOnly.matches(it.label) } * 2 > evs.size) continue
                if (score > bestScore) { bestScore = score; best = evs }
            }
        }
        return best.distinctBy { it.t to it.label }.sortedByDescending { it.t }
    }

    private fun walk(v: Any?, depth: Int, out: MutableList<List<Ev>>) {
        if (depth > 12) return
        when (v) {
            is JSONArray -> {
                val evs = (0 until v.length()).mapNotNull { (v.opt(it) as? JSONObject)?.let(::objEvent) }
                if (evs.isNotEmpty() && evs.size * 2 >= v.length()) out += evs
                for (i in 0 until v.length()) walk(v.opt(i), depth + 1, out)
            }
            is JSONObject -> v.keys().forEach { walk(v.opt(it), depth + 1, out) }
            is String -> {
                // JSON dans une chaîne (fréquent dans les réponses « encapsulées »)
                val s = v.trim()
                if (s.length in 20..2_000_000 && (s.startsWith("{") || s.startsWith("["))) {
                    runCatching { if (s.startsWith("[")) JSONArray(s) else JSONObject(s) }.getOrNull()?.let { walk(it, depth + 1, out) }
                }
            }
        }
    }

    private fun objEvent(o: JSONObject): Ev? {
        var t: Long? = null
        var hour: Pair<Int, Int>? = null
        var label = ""; var labelScore = -1
        var place = ""
        val strings = mutableListOf<String>()
        for (k in o.keys()) {
            val v = o.opt(k)
            if (v is JSONObject) {
                if (placeKey.containsMatchIn(k) && place.isEmpty()) place = placeOf(v)
                else if (labelKey.containsMatchIn(k) && label.isEmpty()) {
                    // { "status": { "label": "…" } }
                    v.keys().asSequence().map { v.opt(it) }.filterIsInstance<String>()
                        .filter { letters.containsMatchIn(it) && !isDateLike(it) && it.length in 3..300 }
                        .maxByOrNull { it.length }?.let { label = it; labelScore = 1 }
                }
                continue
            }
            if (v !is String && v !is Number) continue
            val sv = v.toString().trim()
            if (dateKey.containsMatchIn(k)) {
                val d = if (v is Number) epoch(v) else parseDate(sv)
                if (d != null) { if (t == null) t = d; continue }
                if (hourKey.containsMatchIn(k)) Regex("^(\\d{1,2})[h:](\\d{2})").find(sv)?.let { hour = it.groupValues[1].toInt() to it.groupValues[2].toInt() }
                continue
            }
            if (v !is String || sv.isEmpty()) continue
            strings += sv
            if (placeKey.containsMatchIn(k)) { if (place.isEmpty() && sv.length < 80 && letters.containsMatchIn(sv)) place = sv; continue }
            if (labelKey.containsMatchIn(k) && letters.containsMatchIn(sv) && sv.length in 3..300 && !isDateLike(sv)) {
                val sc = (if (sv.contains(' ')) 4 else 0) + (if (statusOf(sv) != null) 3 else 0) + minOf(sv.length, 60) / 20 +
                    (if (Regex("label|libel|desc|message|text|evenement", RegexOption.IGNORE_CASE).containsMatchIn(k)) 2 else 0)
                if (sc > labelScore) { labelScore = sc; label = sv }
            }
        }
        if (t == null) t = strings.firstNotNullOfOrNull { s -> parseDate(s)?.takeIf { s.length < 40 } }
        if (label.isEmpty()) label = strings.filter { it.contains(' ') && letters.containsMatchIn(it) && !isDateLike(it) && it.length in 5..300 }
            .maxByOrNull { it.length } ?: ""
        val time = t ?: return null
        if (label.isEmpty()) return null
        val withHour = hour?.let { (h, m) ->
            val c = Calendar.getInstance(paris).apply { timeInMillis = time }
            if (c.get(Calendar.HOUR_OF_DAY) == 0 && c.get(Calendar.MINUTE) == 0) { c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m) }
            c.timeInMillis
        } ?: time
        return Ev(withHour, tidy(label), tidy(place))
    }

    private fun placeOf(o: JSONObject): String {
        for (k in listOf("city", "ville", "name", "label", "libelle", "town", "localite", "nom")) {
            o.keys().asSequence().firstOrNull { it.equals(k, true) }?.let { key ->
                val s = o.optString(key); if (s.isNotBlank()) return s
            }
        }
        return ""
    }

    /** Chaîne qui n'est qu'une date (pas « Colis livré le 07/12 »). */
    fun isDateLike(s: String) = parseDate(s) != null && stripDate(s).count { it.isLetter() } < 6

    private fun tidy(s: String) = s.replace(Regex("<[^>]+>"), " ")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toInt().toChar().toString() }
        .replace(Regex("(?i)&#x([0-9a-f]+);")) { m -> m.groupValues[1].toInt(16).toChar().toString() }
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun epoch(v: Number): Long? {
        val d = v.toDouble()
        return when {
            d > 1e12 && d < 4e12 -> d.toLong()
            d > 1e9 && d < 4e9 -> (d * 1000).toLong()
            else -> null
        }
    }

    // ---------- Dates ----------

    private val isoRe = Regex("^(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?)?")
    private val frRe = Regex("(?<!\\d)(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})(?!\\d)(?:[^0-9]{1,8}(\\d{1,2})\\s*[h:]\\s*(\\d{2}))?")
    private val months = listOf("janv", "fevr", "mars", "avr", "mai", "juin", "juil", "aout", "sept", "oct", "nov", "dec")
    private val txtRe = Regex("(?<!\\d)(\\d{1,2})(?:er)?\\s+(janv|fevr?|mars|avr|mai|juin|juil|aout|sept?|oct|nov|dec)[a-z]*\\.?(?:\\s+(\\d{4}))?(?:[^0-9]{1,10}(\\d{1,2})\\s*[h:]\\s*(\\d{2}))?")
    private val msRe = Regex("/Date\\((\\d{12,13})")

    /** Lit une date dans une chaîne (n'importe où dedans), ou null. */
    fun parseDate(s: String): Long? {
        msRe.find(s)?.let { return it.groupValues[1].toLong() }
        isoRe.find(s.trim())?.let { m ->
            val g = m.groupValues
            val zone = g[7].takeIf { it.isNotEmpty() }?.let { if (it == "Z") "UTC" else "GMT" + if (it.contains(':')) it else it.substring(0, 3) + ":" + it.substring(3) }
            return cal(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, g[6].toIntOrNull() ?: 0, zone)
        }
        frRe.find(s)?.let { m ->
            val g = m.groupValues
            var y = g[3].toInt(); if (y < 100) y += 2000
            return cal(y, g[2].toInt(), g[1].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, 0, null)
        }
        txtRe.find(norm(s))?.let { m ->
            val g = m.groupValues
            val mo = months.indexOfFirst { g[2].startsWith(it.take(3)) } + 1
            if (mo == 0) return null
            val explicit = g[3].toIntOrNull()
            val now = Calendar.getInstance(paris)
            var y = explicit ?: now.get(Calendar.YEAR)
            var r = cal(y, mo, g[1].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, 0, null) ?: return null
            // Sans année : « 28 déc. » lu en janvier, c'est l'an passé
            if (explicit == null && r > System.currentTimeMillis() + 7L * 86_400_000) { y -= 1; r = cal(y, mo, g[1].toInt(), g[4].toIntOrNull() ?: 0, g[5].toIntOrNull() ?: 0, 0, null) ?: return null }
            return r
        }
        return null
    }

    private fun cal(y: Int, mo: Int, d: Int, h: Int, mi: Int, se: Int, zone: String?): Long? {
        if (y !in 2000..2100 || mo !in 1..12 || d !in 1..31 || h > 23 || mi > 59) return null
        return Calendar.getInstance(zone?.let { TimeZone.getTimeZone(it) } ?: paris).apply {
            clear(); set(y, mo - 1, d, h, mi, se)
        }.timeInMillis
    }

    // ---------- Texte visible ----------

    private fun lines(text: String) = text.lines().map { it.replace(' ', ' ').trim() }.filter { it.isNotEmpty() }

    /** Événements « date + libellé » trouvés dans le texte ; on ne garde que les libellés qui parlent du colis. */
    fun textEvents(text: String): List<Ev> {
        val ls = lines(text)
        val out = mutableListOf<Ev>()
        for (i in ls.indices) {
            val line = ls[i]
            if (line.length > 160) continue
            val t = parseDate(line) ?: continue
            val rest = stripDate(line)
            val label = when {
                rest.count { it.isLetter() } >= 8 && statusOf(rest) != null -> rest
                else -> listOfNotNull(ls.getOrNull(i + 1), ls.getOrNull(i + 2), ls.getOrNull(i - 1))
                    .firstOrNull { it.length in 4..200 && !isDateLike(it) && statusOf(it) != null && !it.contains('?') && !unfinished.containsMatchIn(norm(it)) }
            } ?: continue
            out += Ev(t, tidy(label))
        }
        if (out.isEmpty()) return emptyList()
        return out.distinctBy { it.t to it.label }.sortedByDescending { it.t }
    }

    private fun stripDate(s: String) = s
        .replace(frRe, " ").replace(Regex("(?i)\\b(lun|mar|mer|jeu|ven|sam|dim)[a-z]*\\.?\\b"), " ")
        .replace(Regex("(?i)\\d{1,2}(er)?\\s+(janv|f[ée]vr?|mars|avr|mai|juin|juil|ao[uû]t|sept?|oct|nov|d[ée]c)[a-zéû]*\\.?(\\s+\\d{4})?"), " ")
        .replace(Regex("\\b\\d{1,2}\\s*[h:]\\s*\\d{2}\\b"), " ").replace(Regex("^[\\s,:;|•·-]+|[\\s,:;|•·-]+$"), "")
        .replace(Regex("\\s+"), " ").trim()

    /** Dernier recours : une phrase de statut près du numéro de suivi. */
    fun statusFromText(text: String, number: String): St? {
        val ls = lines(text)
        val num = Carrier.clean(number)
        val at = ls.indexOfFirst { num.length >= 6 && Carrier.clean(it).contains(num) }
        // Sans le numéro sur la page, le texte n'est que menus et publicités : on ne devine rien
        if (at < 0) return null
        // Juste sous le numéro seulement : plus bas, ce sont des menus (« Hub de fret », « Colis bloqué en transit »…)
        // Amazon : le statut (« Livré le… », « Arrivée prévue… ») est plus bas que le numéro de commande
        val zone = ls.drop(at).take(if (number.length == 17 && number.all { it.isDigit() }) 60 else 8)
        return zone.filter { it.length in 4..120 && !it.contains('?') }.firstNotNullOfOrNull { statusOf(it) }
    }
}
