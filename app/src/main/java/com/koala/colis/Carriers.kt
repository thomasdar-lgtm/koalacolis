package com.koala.colis

import android.net.Uri
import androidx.compose.ui.graphics.Color

enum class Carrier(
    val label: String,
    val short: String,
    val bg: Color,
    val fg: Color,
    val needsCp: Boolean = false,
    private val pattern: String,
    private val hosts: List<String> = emptyList(),
) {
    LAPOSTE("Colissimo / La Poste", "LP", Color(0xFFFFD100), Color(0xFF00071A),
        pattern = "https://www.laposte.fr/outils/suivre-vos-envois?code={n}", hosts = listOf("laposte", "colissimo")),
    CHRONOPOST("Chronopost", "CH", Color(0xFF0B4DA2), Color.White,
        pattern = "https://www.chronopost.fr/tracking-no-cms/suivi-page?listeNumerosLT={n}&langue=fr", hosts = listOf("chronopost")),
    MONDIAL("Mondial Relay", "MR", Color(0xFFD4001A), Color.White, needsCp = true,
        pattern = "https://www.mondialrelay.fr/suivi-de-colis/?numeroExpedition={n}&codePostal={cp}", hosts = listOf("mondialrelay")),
    DPD("DPD", "DPD", Color(0xFFDC0032), Color.White,
        pattern = "https://trace.dpd.fr/fr/trace/{n}", hosts = listOf("dpd.")),
    GLS("GLS", "GLS", Color(0xFF061AB1), Color(0xFFFFD100),
        pattern = "https://gls-group.com/FR/fr/suivi-colis?match={n}", hosts = listOf("gls-")),
    UPS("UPS", "UPS", Color(0xFF351C15), Color(0xFFFFB500),
        pattern = "https://www.ups.com/track?loc=fr_FR&tracknum={n}&requester=ST/trackdetails", hosts = listOf("ups.com")),
    DHL("DHL", "DHL", Color(0xFFFFCC00), Color(0xFFD40511),
        pattern = "https://www.dhl.com/fr-fr/home/suivi.html?tracking-id={n}&submit=1", hosts = listOf("dhl.")),
    COLISPRIVE("Colis Privé", "CP", Color(0xFFE5005A), Color.White,
        pattern = "https://www.colisprive.com/moncolis/pages/detailColis.aspx?numColis={n}", hosts = listOf("colisprive")),
    OTHER("Autre (suivi universel)", "?", Color(0xFF253661), Color.White,
        pattern = "https://parcelsapp.com/fr/tracking/{n}", hosts = listOf("parcelsapp")),
    ;

    fun url(n: String, cp: String = "") = pattern.replace("{n}", Uri.encode(n)).replace("{cp}", Uri.encode(cp))

    companion object {
        fun clean(n: String) = n.uppercase().filter { it.isLetterOrDigit() }

        /** Transporteurs possibles pour un numéro, le plus probable en premier. */
        fun detect(raw: String): List<Carrier> {
            val n = clean(raw)
            val digits = n.all { it.isDigit() }
            return when {
                n.isEmpty() -> emptyList()
                Regex("^1Z[0-9A-Z]{16}$").matches(n) -> listOf(UPS)
                // Format international (LA123456789FR…) : La Poste suit aussi les envois Chronopost
                Regex("^[A-Z]{2}\\d{9}[A-Z]{2}$").matches(n) ->
                    if (n.startsWith("X") || n.startsWith("EE")) listOf(CHRONOPOST, LAPOSTE) else listOf(LAPOSTE, CHRONOPOST)
                // Colissimo / lettre suivie : 6A12345678901, 8R…, 1K…
                Regex("^\\d[A-Z]\\d{11}$").matches(n) -> listOf(LAPOSTE)
                Regex("^(JJD|JVGL|GM|LX|RX)[0-9A-Z]{8,}$").matches(n) -> listOf(DHL, OTHER)
                digits && n.length == 8 -> listOf(MONDIAL, OTHER)
                digits && n.length == 10 -> listOf(DHL, COLISPRIVE, OTHER)
                digits && n.length == 11 -> listOf(GLS, CHRONOPOST, OTHER)
                digits && n.length == 12 -> listOf(MONDIAL, OTHER)
                digits && n.length == 14 -> listOf(DPD, CHRONOPOST, OTHER)
                digits && n.length == 16 -> listOf(COLISPRIVE, OTHER)
                else -> listOf(OTHER)
            }
        }

        fun fromHost(host: String): Carrier? = entries.firstOrNull { c -> c.hosts.any { host.contains(it) } }
    }
}

/** Ce qu'on a pu tirer d'un texte partagé (SMS, mail, lien de suivi). */
data class Guess(val number: String, val carrier: Carrier?, val postcode: String)

object ShareParser {
    private val urlRe = Regex("https?://\\S+")
    private val tokenRe = Regex("(?<![A-Za-z0-9])[A-Za-z0-9]{8,30}(?![A-Za-z0-9])")

    fun parse(text: String): Guess? {
        // 1. Lien de suivi : transporteur d'après le site, numéro d'après les paramètres
        for (m in urlRe.findAll(text)) {
            val u = runCatching { Uri.parse(m.value.trimEnd('.', ',', ')', ';')) }.getOrNull() ?: continue
            val c = Carrier.fromHost(u.host?.lowercase() ?: "") ?: continue
            val cp = u.getQueryParameter("codePostal") ?: ""
            val fromQuery = u.queryParameterNames.firstNotNullOfOrNull { k -> u.getQueryParameter(k)?.takeIf { looksLikeNumber(it) } }
            val num = fromQuery ?: u.pathSegments.lastOrNull { looksLikeNumber(it) }
            if (num != null) return Guess(Carrier.clean(num), c, cp)
        }
        // 2. Numéro dans le texte, sans les liens
        val plain = urlRe.replace(text, " ")
        val cands = tokenRe.findAll(plain).map { it.value.uppercase() }.filter { looksLikeNumber(it) }.toList()
        val best = cands.maxByOrNull { rank(it) } ?: return null
        val cp = Regex("(?<!\\d)(\\d{5})(?!\\d)").find(plain.replace(best, " "))?.value ?: ""
        return Guess(best, null, if (Carrier.detect(best).firstOrNull() == Carrier.MONDIAL) cp else "")
    }

    /** Contenu d'un code-barres : lien, texte ou numéro brut. */
    fun fromBarcode(raw: String): Guess? {
        parse(raw)?.let { return it }
        val n = Carrier.clean(raw)
        return if (n.length in 8..30 && n.count { it.isDigit() } >= 6) Guess(n, null, "") else null
    }

    fun looksLikeNumber(s: String): Boolean {
        val n = s.uppercase()
        if (n.length !in 8..30 || !n.all { it.isLetterOrDigit() }) return false
        val d = n.count { it.isDigit() }
        // Numéro de téléphone (06…, 01…)
        if (d == n.length && n.length == 10 && n[0] == '0') return false
        return d >= 6 && d * 2 >= n.length
    }

    /** Les formats bien reconnus passent avant les simples suites de chiffres. */
    private fun rank(n: String): Int {
        val c = Carrier.detect(n)
        return when (c.firstOrNull()) {
            Carrier.UPS, Carrier.LAPOSTE, Carrier.CHRONOPOST -> 100
            Carrier.OTHER, null -> 0
            else -> 50
        } + n.length
    }
}
