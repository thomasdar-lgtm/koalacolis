package com.koala.colis

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SuiviTest {
    private val recu = Parcel(id = "a", number = "XY123456789FR", carrier = Carrier.CHRONOPOST, name = "Cadeau", outgoing = false, postcode = "40100", status = St.OUT, ref = "i42")
    private val envoi = recu.copy(id = "b", outgoing = true)

    @Test fun seulsLesColisARecevoirSansNumero() {
        val c = Suivi.cursor(listOf(recu, envoi))
        assertEquals(1, c.count); c.moveToFirst()
        assertEquals("a", c.getString(c.getColumnIndexOrThrow("id"))); assertEquals("i42", c.getString(c.getColumnIndexOrThrow("ref")))
        assertEquals("OUT", c.getString(c.getColumnIndexOrThrow("statut")))
        val tout = (0 until c.columnCount).joinToString { c.getString(it) }
        assertFalse("XY123456789FR" in tout); assertFalse("40100" in tout)
    }

    @Test fun autreAppliRefusee() {
        assertTrue(Suivi.allowed("com.koala.koalanotes")); assertFalse(Suivi.allowed("com.autre.appli")); assertFalse(Suivi.allowed(null))
    }

    @Test fun laReferenceEstGardee() {
        assertEquals("i42", Store.decode(Store.encode(listOf(recu)))[0].ref)
        // Colis enregistrés avant cette version
        assertEquals("", Store.decode(Store.encode(listOf(recu)).replace("\"ref\":\"i42\",", "").replace(",\"ref\":\"i42\"", ""))[0].ref)
    }
}
