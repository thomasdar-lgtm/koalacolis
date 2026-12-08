package com.koala.colis

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    @Test
    fun allerRetour() {
        Store.init(ApplicationProvider.getApplicationContext())
        val a = Parcel(id = "a", number = "12345678", carrier = Carrier.MONDIAL, name = "Lot Évoli", outgoing = true, postcode = "1000",
            status = St.PICKUP, events = listOf(Ev(1765000000000, "Colis disponible au Point Relais", "Bruxelles")), eta = 1765500000000)
        val b = Parcel(id = "b", number = "6A12345678901", carrier = Carrier.LAPOSTE, name = "", outgoing = false)
        Store.setAll(listOf(a, b))
        val file = Backup.export()
        Store.setAll(listOf(b))
        assertEquals(1, Backup.merge(file))
        assertEquals(a, Store.get("a"))
        assertEquals(0, Backup.merge(file)) // déjà là : rien n'est dupliqué ni écrasé
        assertEquals(2, Store.state.value.size)
    }
}
