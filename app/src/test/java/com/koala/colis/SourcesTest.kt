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
class SourcesTest {
    @Test
    fun outlookCoupeParDefaut() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Store.init(ctx); Suggestions.init(ctx)
        assertEquals(false, Sources.allowed(ctx, "com.microsoft.office.outlook"))
        assertEquals(true, Sources.allowed(ctx, "com.google.android.gm"))
        // Couper Gmail retire ses colis repérés en attente
        Suggestions.offer(Suggestion("6A55555555555", null, "", false, "com.google.android.gm", "Colissimo 6A55555555555"))
        Sources.set(ctx, "com.google.android.gm", false)
        assertEquals(false, Sources.allowed(ctx, "com.google.android.gm"))
        assertEquals(0, Suggestions.state.value.count { it.source == "com.google.android.gm" })
        Sources.set(ctx, "com.google.android.gm", true)
        Sources.set(ctx, "com.microsoft.office.outlook", true)
        assertEquals(true, Sources.allowed(ctx, "com.microsoft.office.outlook"))
    }
}
