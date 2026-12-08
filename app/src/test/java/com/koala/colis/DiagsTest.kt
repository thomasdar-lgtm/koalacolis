package com.koala.colis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagsTest {
    @Test
    fun seulementLesProblemes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Diags.clear(ctx)
        val p = Parcel(id = "dhl", number = "1234567890", carrier = Carrier.DHL, name = "", outgoing = false)
        Diags.record(ctx, p, "page sans suivi", Extract.Result(St.UNKNOWN, emptyList(), "aucune"))
        assertEquals(1, Diags.count(ctx))
        // Lecture réussie ensuite : le diagnostic du colis disparaît
        Diags.record(ctx, p, "ok", Extract.Result(St.TRANSIT, listOf(Ev(0, "En transit")), "json"))
        assertEquals(0, Diags.count(ctx))
        // Échec réseau (pas de résultat) : gardé
        Diags.record(ctx, p, "erreur", null)
        assertEquals(1, Diags.count(ctx))
    }
}
