package com.koala.colis

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveTest {
    @Test
    fun livresDePlusDe7Jours() {
        Store.init(ApplicationProvider.getApplicationContext())
        val d = 86_400_000L; val now = System.currentTimeMillis()
        Store.setAll(listOf(
            Parcel(id = "vieux", number = "6A00000000001", carrier = Carrier.LAPOSTE, name = "", outgoing = false, status = St.DELIVERED, events = listOf(Ev(now - 8 * d, "Votre colis est livré"))),
            Parcel(id = "recent", number = "6A00000000002", carrier = Carrier.LAPOSTE, name = "", outgoing = false, status = St.DELIVERED, events = listOf(Ev(now - 2 * d, "Votre colis est livré"))),
            Parcel(id = "encours", number = "6A00000000003", carrier = Carrier.LAPOSTE, name = "", outgoing = false, status = St.TRANSIT, events = listOf(Ev(now - 20 * d, "En transit"))),
        ))
        assertEquals(1, Sync.autoArchive(now))
        assertEquals(true, Store.get("vieux")!!.archived)
        assertEquals(false, Store.get("recent")!!.archived)
        assertEquals(false, Store.get("encours")!!.archived)
        assertEquals(0, Sync.autoArchive(now))
    }
}
