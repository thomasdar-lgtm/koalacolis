package com.koala.colis

/**
 * Résumé court d'un colis repéré : « Boutique · article » (ex. « Vinted · Psykokwak »,
 * « Nature & Découvertes · commande n°2612DHSIU »), tiré de l'expéditeur et du texte de la notification.
 * Chaîne vide si rien d'utile n'est trouvé (on affiche alors le message brut).
 */
object Summary {
    private val mailApps = setOf("com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email.provider", "com.yahoo.mobile.client.android.mail")

    fun of(s: Suggestion, appName: String = ""): String {
        val text = s.excerpt.replace(Regex("\\s+"), " ")
        val shop = shop(s.title, text, s.source, appName)
        val item = item(shop, text)
        return listOf(shop, item).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /** Nom du colis proposé à l'ajout. */
    fun name(s: Suggestion, appName: String = "") = of(s, appName).take(60)

    internal fun shop(title: String, text: String, source: String, appName: String): String {
        val all = "$title $text"
        if (Regex("vinted", RegexOption.IGNORE_CASE).containsMatchIn(all) || source == "fr.vinted") return "Vinted"
        // « votre commande Nature & Découvertes n°… », « commande Fnac n°… »
        Regex("commande (?:chez |sur )?([A-ZÀ-Ý][\\p{L}&'’ .-]{1,40}?) ?(?:n°|no|nº|#)", RegexOption.IGNORE_CASE).find(text)
            ?.groupValues?.get(1)?.trim()?.takeIf { it.lowercase() !in setOf("votre", "ta", "ma", "la") }?.let { return it }
        val t = title.replace(Regex("^(l['’]équipe|l['’]equipe|team|service client|le service client)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<.*?>|\\(.*?\\)"), "").trim()
        if (t.isNotEmpty() && !t.contains('@') && t.length <= 40) return t
        if (source !in mailApps && appName.isNotEmpty() && !appName.contains('.')) return appName
        return ""
    }

    internal fun item(shop: String, text: String): String {
        if (shop == "Vinted") {
            // « Bordereau d'envoi Vinted - à utiliser avant le 23/12/2026 13 h 21 pour Poissirène, Stari, Tiplouf »
            Regex("à utiliser avant le (\\d{1,2}/\\d{1,2})[^p]*?pour (.+?)(?= Bordereau| Bonjour| Salut|\\. |$)").find(text)?.let {
                return it.groupValues[2].trim().trimEnd('.', ',') + " · avant le " + it.groupValues[1]
            }
            Regex("[«“\"](.{2,60}?)[»”\"]").find(text)?.let { return it.groupValues[1].trim() }
            Regex("(?:pour|article|commande) :? ?(.{2,60}?)(?= a été| est | Bonjour|\\. |$)").find(text)?.let { return it.groupValues[1].trim() }
            return ""
        }
        Regex("(?:commande|order)[^n]{0,40}?(?:n°|nº|no\\.?|#) ?([A-Z0-9-]{4,})", RegexOption.IGNORE_CASE).find(text)?.let {
            return "commande n°" + it.groupValues[1]
        }
        return ""
    }
}
