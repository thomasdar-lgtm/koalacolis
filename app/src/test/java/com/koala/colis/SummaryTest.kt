package com.koala.colis

import org.junit.Assert.assertEquals
import org.junit.Test

/** Textes réels des colis repérés (captures du 16/12/2026). */
class SummaryTest {
    private fun sug(text: String, title: String = "", src: String = "com.google.android.gm") =
        Suggestion("20496072", Carrier.MONDIAL, "", true, src, text, title = title)

    @Test
    fun vintedPlusieursArticles() {
        val s = sug("L'équipe Vinted 📎 Bordereau d'envoi Vinted - à utiliser avant le 23/12/2026 13 h 21 pour Poissirène, Stari, Tiplouf, Hypotrempe Bordereau d'envoi Vinted - à utiliser avant le 23/12/2026 13 h 21 pour Poissirène, Stari, Tiplouf, Hypotrempe Bonjour thom.d4", "L'équipe Vinted")
        assertEquals("Vinted · Poissirène, Stari, Tiplouf, Hypotrempe · avant le 23/12", Summary.of(s, "Gmail"))
    }

    @Test
    fun vintedUnArticleSansTitre() {
        val s = sug("L'équipe Vinted 📎 Bordereau d'envoi Vinted - à utiliser avant le 22/12/2026 13 h 39 pour Psykokwak Bordereau d'envoi Vinted - à utiliser avant le 22/12/2026 13")
        assertEquals("Vinted · Psykokwak · avant le 22/12", Summary.of(s, "Gmail"))
    }

    @Test
    fun natureEtDecouvertes() {
        val s = sug("votre_commande Merci pour votre commande Nature & Découvertes n°2612DHSIU Merci pour votre commande Nature & Découvertes n°2612DHSIU Ceci est un email automatiq")
        assertEquals("Nature & Découvertes · commande n°2612DHSIU", Summary.of(s, "Gmail"))
    }

    @Test
    fun expediteurSeul() {
        assertEquals("Fnac", Summary.of(sug("Votre colis est en route, suivez-le ici 6A12345678901", "Fnac"), "Gmail"))
    }

    @Test
    fun vintedSansArticle() {
        assertEquals("Vinted", Summary.of(sug("Tu as vendu un article ! Envoie le colis avec Mondial Relay", src = "fr.vinted"), "Vinted"))
    }

    @Test
    fun rienDUtile() {
        assertEquals("", Summary.of(sug("Votre colis 6A12345678901 arrive demain"), "Gmail"))
    }
}
