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
class InboxTest {
    @Test
    fun ajoutEtComplement() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Store.init(ctx); Suggestions.init(ctx)
        Store.setAll(emptyList())
        // La notification Vinted est arrivée d'abord (sans code postal)
        Suggestions.offer(Suggestion("17907334", Carrier.MONDIAL, "", true, "fr.vinted", "Envoie le colis Mondial Relay 17907334"))
        val id = Inbox.addOutgoing(ctx, "17907334", "MONDIAL", "17200", "Dominique")!!
        val p = Store.get(id)!!
        assertEquals(Carrier.MONDIAL, p.carrier); assertEquals("17200", p.postcode); assertEquals(true, p.outgoing)
        assertEquals(0, Suggestions.state.value.count { it.number == "17907334" })
        // Deuxième envoi du même bordereau : pas de doublon, rien d'écrasé
        assertEquals(id, Inbox.addOutgoing(ctx, "17907334", "MONDIAL", "99999", "Autre"))
        assertEquals(1, Store.state.value.size)
        assertEquals("17200", Store.get(id)!!.postcode)
    }
}
