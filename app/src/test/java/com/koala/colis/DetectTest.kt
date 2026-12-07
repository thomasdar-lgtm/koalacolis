package com.koala.colis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DetectTest {
    private val sms = "com.samsung.android.messaging"

    @Test
    fun smsTransporteur() {
        val s = Detector.find("Colissimo : votre colis 6A12345678901 sera livré demain", sms)!!
        assertEquals("6A12345678901", s.number)
        assertEquals(Carrier.LAPOSTE, Carrier.detect(s.number).first())
    }

    @Test
    fun venteVinted() {
        val s = Detector.find("Tu as vendu un article ! Envoie le colis avec Mondial Relay. Numéro de suivi : 12345678", "fr.vinted")!!
        assertTrue(s.outgoing)
        assertEquals("12345678", s.number)
    }

    @Test
    fun transporteurNomme() {
        // Mail / notif Vinted réels : numéro Mondial Relay à 11 chiffres
        val s = Detector.find("Mondial Relay : ton colis 24965854078 a été déposé", "fr.vinted")!!
        assertEquals(Carrier.MONDIAL, s.carrier)
        val g = Detector.find("Ton colis GLS 24965854078 est en route", "com.google.android.gm")!!
        assertEquals(Carrier.GLS, g.carrier)
        // Sans nom : Mondial Relay par défaut pour 11 chiffres
        assertEquals(Carrier.MONDIAL, Carrier.detect("24965854078").first())
    }

    @Test
    fun fauxPositifs() {
        assertNull(Detector.find("Ton code de vérification est 12345678", sms))
        assertNull(Detector.find("Votre commande 12345678901 est confirmée", "com.amazon.mShop.android.shopping"))
        assertNull(Detector.find("Colis 6A12345678901", "com.koala.colis"))
    }
}
