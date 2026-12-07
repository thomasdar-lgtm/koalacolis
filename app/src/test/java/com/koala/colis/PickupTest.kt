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
class PickupTest {
    private val day = 86_400_000L
    private val now = System.currentTimeMillis()

    @Test
    fun mondialRelay5Jours() {
        val p = Parcel(number = "12345678", carrier = Carrier.MONDIAL, name = "", outgoing = false, status = St.PICKUP,
            events = listOf(Ev(now - 1 * day, "Colis disponible au Point Relais"), Ev(now - 2 * day, "Colis en cours d'acheminement")))
        assertEquals(4, Pickup.deadline(p, now)!!.daysLeft)
    }

    @Test
    fun laPosteConsigneEtRelais() {
        val consigne = Parcel(number = "6A12345678901", carrier = Carrier.LAPOSTE, name = "", outgoing = false, status = St.PICKUP,
            events = listOf(Ev(now, "Votre colis est disponible dans la consigne Pickup Station")))
        assertEquals(5, Pickup.deadline(consigne, now)!!.daysLeft)
        val relais = consigne.copy(events = listOf(Ev(now, "Votre colis est disponible chez votre commerçant Pickup")))
        assertEquals(14, Pickup.deadline(relais, now)!!.daysLeft)
    }

    @Test
    fun pasEnRelais() {
        val p = Parcel(number = "12345678", carrier = Carrier.MONDIAL, name = "", outgoing = false, status = St.TRANSIT)
        assertNull(Pickup.deadline(p))
        val dl = Pickup.deadline(p.copy(status = St.PICKUP, events = listOf(Ev(now - 6 * day, "Colis disponible au Point Relais"))), now)!!
        assertTrue(dl.daysLeft < 0)
    }
}
