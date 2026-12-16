package com.koala.colis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarrierTest {
    @Test
    fun detection() {
        assertEquals(Carrier.LAPOSTE, Carrier.detect("6A12345678901").first())
        assertEquals(Carrier.LAPOSTE, Carrier.detect("la 123 456 789 fr").first())
        assertEquals(Carrier.CHRONOPOST, Carrier.detect("XY123456789FR").first())
        assertEquals(Carrier.UPS, Carrier.detect("1Z999AA10123456784").first())
        // Bordereaux Chronopost Vinted réels (09-10/12)
        assertEquals(Carrier.CHRONOPOST, Carrier.detect("XW698347650TS").first())
        assertEquals(Carrier.CHRONOPOST, Carrier.detect("ZU002797914JF").first())
        assertEquals(Carrier.MONDIAL, Carrier.detect("12345678").first())
        assertEquals(Carrier.FEDEX, Carrier.detect("7712 3456 7890").first())
        assertEquals(Carrier.FEDEX, Carrier.detect("612345678901234").first())
        assertEquals(Carrier.FEDEX, ShareParser.parse("FedEx : votre colis 771234567890 est en route")!!.carrier)
        assertEquals("771234567890", ShareParser.fromBarcode("9622001900000000000000771234567890")!!.number)
        assertEquals(Carrier.DPD, Carrier.detect("25012345678901").first())
        assertEquals(Carrier.OTHER, Carrier.detect("ABC").first())
    }

    @Test
    fun liens() {
        assertTrue(Carrier.MONDIAL.url("12345678", "40465").contains("numeroExpedition=12345678&codePostal=40465"))
        assertTrue(Carrier.LAPOSTE.url("6A12345678901").endsWith("code=6A12345678901"))
    }

    @Test
    fun codeBarresMondialRelay() {
        val g = ShareParser.fromBarcode("56179073340101008533267930")!!
        assertEquals("17907334", g.number)
        assertEquals(Carrier.MONDIAL, g.carrier)
    }

    @Test
    fun codePostalEtiquette() {
        // Texte de l'étiquette Mondial Relay réelle du 07/12 (tel que lu par la reconnaissance de texte)
        val t = "56179073340101008533267930\nExpediteur\nThomas\nUser\nFR-40465\nPontonx-sur-l'Adour\nFR / R02\n24R\nAG 853\n" +
            "N 00- 1718\nT 26793\nDestinataire\nSORCE DOMINIQUE\nV AND B ROYAN\n3 RUE HENRI MATISSE\n17200 ROYAN FR\n24R\n1/1\nNIORT\n" +
            "N° Expédition\nDate d'envoi\n17907334\n07/12/2026"
        assertEquals("17200", Label.postcode(t))
        assertEquals("", Label.postcode("FR-40465 Pontonx-sur-l'Adour"))
    }

    @Test
    fun recherche() {
        val p = Parcel(number = "17907334", carrier = Carrier.MONDIAL, name = "Lot Évoli pour Julie", outgoing = true,
            events = listOf(Ev(0, "Colis disponible au Point Relais")))
        assertTrue(Search.matches(p, "evoli"))
        assertTrue(Search.matches(p, "julie mondial"))
        assertTrue(Search.matches(p, "1790 7334"))
        assertTrue(Search.matches(p, "relais"))
        assertTrue(Search.matches(p, ""))
        assertEquals(false, Search.matches(p, "pikachu"))
    }

    @Test
    fun amazon() {
        val g = ShareParser.parse("Amazon.fr : votre commande n° 402-1234567-7654321 a été expédiée")!!
        assertEquals("40212345677654321", g.number); assertEquals(Carrier.AMAZON, g.carrier)
        assertTrue(Carrier.AMAZON.url(g.number).endsWith("orderID=402-1234567-7654321"))
        val s = Detector.find("Votre commande Amazon 402-1234567-7654321 arrive demain", "com.google.android.gm")!!
        assertEquals(Carrier.AMAZON, s.carrier)
        // Sans « Amazon » dans le texte, ce format n'est pas pris
        assertEquals(null, ShareParser.parse("Référence 402-1234567-7654321"))
    }

    @Test
    fun partage() {
        val a = ShareParser.parse("Suivez votre colis : https://www.mondialrelay.fr/suivi-de-colis/?numeroExpedition=12345678&codePostal=40465")!!
        assertEquals("12345678", a.number); assertEquals(Carrier.MONDIAL, a.carrier); assertEquals("40465", a.postcode)
        val b = ShareParser.parse("Votre colis Colissimo 6A12345678901 arrive demain. Infos au 0612345678")!!
        assertEquals("6A12345678901", b.number)
        val c = ShareParser.parse("Ton colis DPD n° 25012345678901 est en route")!!
        assertEquals("25012345678901", c.number)
        assertEquals(null, ShareParser.parse("Rendez-vous à 18h chez Cindy"))
    }
}
