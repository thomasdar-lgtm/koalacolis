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
    // FedEx (et l'ex-TNT) : 12 chiffres (Express), 15 (Ground), 20 ou 22 (SmartPost)
    FEDEX("FedEx", "FDX", Color(0xFF4D148C), Color(0xFFFF6600),
        pattern = "https://www.fedex.com/fedextrack/?trknbr={n}&locale=fr_FR", hosts = listOf("fedex.")),
    // Depuis la refonte (déc. 2026), le suivi demande aussi le code postal du destinataire
    COLISPRIVE("Colis Privé", "CP", Color(0xFFE5005A), Color.White, needsCp = true,
        pattern = "https://www.colisprive.com/moncolis/colis-iframe.aspx?lang=fr&numColis={n}", hosts = listOf("colisprive")),
    // Commande Amazon (402-1234567-1234567) : suivi dans le compte Amazon, après connexion dans l'appli
    AMAZON("Amazon", "AMZ", Color(0xFF232F3E), Color(0xFFFF9900),
        pattern = "https://www.amazon.fr/gp/your-account/order-details?orderID={n}", hosts = listOf("amazon.")),
    OTHER("Autre (suivi universel)", "?", Color(0xFF253661), Color.White,
        pattern = "https://parcelsapp.com/fr/tracking/{n}", hosts = listOf("parcelsapp")),
    ;

    fun url(n: String, cp: String = "") = when {
        // Numéro de suivi Amazon (FR…, TBA…) : page publique de suivi ; n° de commande (17 chiffres) : page de la commande
        this == AMAZON && !(n.length == 17 && n.all { it.isDigit() }) -> "https://track.amazon.fr/tracking/" + Uri.encode(n)
        else -> pattern.replace("{n}", Uri.encode(if (this == AMAZON) amazonId(n) else n)).replace("{cp}", Uri.encode(cp))
    }

    companion object {
        fun clean(n: String) = n.uppercase().filter { it.isLetterOrDigit() }

        /** Transporteurs possibles pour un numéro, le plus probable en premier. */
        fun detect(raw: String): List<Carrier> {
            val n = clean(raw)
            val digits = n.all { it.isDigit() }
            return when {
                n.isEmpty() -> emptyList()
                Regex("^1Z[0-9A-Z]{16}$").matches(n) -> listOf(UPS)
                Regex("^TB[ACM]\\d{9,13}$").matches(n) -> listOf(AMAZON)
                Regex("^FR\\d{10}$").matches(n) -> listOf(AMAZON, OTHER)
                // Format international (LA123456789FR…) : La Poste suit aussi les envois Chronopost
                Regex("^[A-Z]{2}\\d{9}[A-Z]{2}$").matches(n) ->
                    // La Poste finit par FR ; Chronopost finit par d'autres lettres (XW…TS, ZU…JF : bordereaux Vinted réels)
                    if (n.startsWith("X") || n.startsWith("EE") || !n.endsWith("FR")) listOf(CHRONOPOST, LAPOSTE) else listOf(LAPOSTE, CHRONOPOST)
                // Colissimo / lettre suivie : 6A12345678901, 8R…, 1K…
                Regex("^\\d[A-Z]\\d{11}$").matches(n) -> listOf(LAPOSTE)
                Regex("^(JJD|JVGL|GM|LX|RX)[0-9A-Z]{8,}$").matches(n) -> listOf(DHL, OTHER)
                digits && n.length == 8 -> listOf(MONDIAL, OTHER)
                digits && n.length == 10 -> listOf(DHL, COLISPRIVE, OTHER)
                digits && n.length == 11 -> listOf(MONDIAL, GLS, CHRONOPOST, OTHER)
                digits && n.length == 12 -> listOf(FEDEX, MONDIAL, OTHER)
                digits && n.length == 14 -> listOf(DPD, CHRONOPOST, OTHER)
                digits && n.length == 15 -> listOf(FEDEX, OTHER)
                digits && n.length == 16 -> listOf(COLISPRIVE, OTHER)
                digits && n.length == 17 -> listOf(AMAZON, OTHER)
                digits && (n.length == 20 || n.length == 22) -> listOf(FEDEX, OTHER)
                else -> listOf(OTHER)
            }
        }

        /** 40212345671234567 → 402-1234567-1234567 */
        fun amazonId(n: String): String { val d = clean(n); return if (d.length == 17) "${d.substring(0, 3)}-${d.substring(3, 10)}-${d.substring(10)}" else n }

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
        // 2. Commande Amazon (402-1234567-1234567) : le seul « numéro » donné par Amazon pour ses propres livraisons
        Regex("(?<![\\d-])(\\d{3})-(\\d{7})-(\\d{7})(?![\\d-])").find(text)?.let { m ->
            if (Extract.norm(text).contains("amazon")) return Guess(m.groupValues.drop(1).joinToString(""), Carrier.AMAZON, "")
        }
        // 3. Numéro dans le texte, sans les liens
        val plain = urlRe.replace(text, " ")
        // Le mot juste avant le numéro dit ce que c'est : « suivi » oui, « transaction » / « commande » non
        val cands = tokenRe.findAll(plain).filter { looksLikeNumber(it.value) }.mapNotNull { m ->
            val before = Extract.norm(plain.substring(maxOf(0, m.range.first - 40), m.range.first))
            when {
                otherRe.containsMatchIn(before) -> null
                trackRe.containsMatchIn(before) -> m.value.uppercase() to 1000
                else -> m.value.uppercase() to 0
            }
        }.toList()
        val best = cands.maxByOrNull { it.second + rank(it.first) }?.first ?: return null
        val named = named(text, best)
        // Pas de code postal deviné dans un texte (n'importe quel nombre à 5 chiffres s'y glissait) :
        // seul un lien de suivi Mondial Relay le donne avec certitude
        return Guess(best, named, "")
    }

    private val tail = "[^a-z0-9]{0,4}(n ?o?|no|numero|num|#|id)?[^a-z0-9]{0,4}(de [a-z]+ ?)?[^a-z0-9]{0,4}$"
    private val otherRe = Regex("(transaction|commande|order|facture|reference|ref|achat|paiement|payment|client|code de verification|code)$tail")
    private val trackRe = Regex("(suivi|tracking|track|colis|expedition|envoi|parcel|lt)$tail")

    private val names = listOf(
        Carrier.MONDIAL to Regex("mondial ?relay"), Carrier.CHRONOPOST to Regex("chronopost|shop2shop"),
        Carrier.LAPOSTE to Regex("colissimo|la poste"), Carrier.COLISPRIVE to Regex("colis prive"), Carrier.AMAZON to Regex("amazon"),
        Carrier.DPD to Regex("(?<![a-z])dpd(?![a-z])"), Carrier.GLS to Regex("(?<![a-z])gls(?![a-z])"),
        Carrier.UPS to Regex("(?<![a-z])ups(?![a-z])"), Carrier.FEDEX to Regex("fed ?ex|(?<![a-z])tnt(?![a-z])"), Carrier.DHL to Regex("(?<![a-z])dhl(?![a-z])"),
    )

    /** Transporteur nommé dans le texte (« Mondial Relay », « Chronopost »…), s'il est compatible avec le numéro. */
    fun named(text: String, number: String): Carrier? {
        val n = Extract.norm(text)
        val found = names.filter { it.second.containsMatchIn(n) }.map { it.first }
        if (found.isEmpty()) return null
        val possible = Carrier.detect(number)
        val digits = number.all { it.isDigit() }
        // Un format très reconnaissable (UPS 1Z…, Colissimo 6A…) n'est pas contredit par un nom cité
        return found.firstOrNull { it in possible } ?: if (digits) found.first() else null
    }

    /** Contenu d'un code-barres : lien, texte ou numéro brut. */
    fun fromBarcode(raw: String): Guess? {
        val n0 = Carrier.clean(raw)
        // Étiquette Mondial Relay : code-barres de 26 chiffres, le n° d'expédition (8 chiffres) est aux positions 3 à 10
        // ex. 56 17907334 0101008533267930 → 17907334 (étiquette réelle du 07/12/2026)
        if (n0.length == 26 && n0.all { it.isDigit() }) return Guess(n0.substring(2, 10), Carrier.MONDIAL, "")
        // Étiquette FedEx : code-barres de 34 chiffres, le n° de suivi est à la fin (12 chiffres)
        if (n0.length == 34 && n0.all { it.isDigit() }) return Guess(n0.takeLast(12), Carrier.FEDEX, "")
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
