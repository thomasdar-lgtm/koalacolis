package com.koala.colis

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Logos des transporteurs : l'icône officielle de leur site, téléchargée une fois puis gardée sur le téléphone.
 * Sans connexion ou si un site n'a pas d'icône, on garde le badge à initiales.
 */
object Logos {
    private val domains = mapOf(
        Carrier.LAPOSTE to "colissimo.fr",
        Carrier.CHRONOPOST to "chronopost.fr",
        Carrier.MONDIAL to "mondialrelay.fr",
        Carrier.DPD to "dpd.fr",
        Carrier.GLS to "gls-group.com",
        Carrier.UPS to "ups.com",
        Carrier.DHL to "dhl.com",
        Carrier.COLISPRIVE to "colisprive.com",
    )
    val images = mutableStateMapOf<Carrier, ImageBitmap>()
    private val tried = mutableSetOf<Carrier>()

    suspend fun ensure(ctx: Context, c: Carrier) {
        if (images.containsKey(c)) return
        val domain = domains[c] ?: return
        synchronized(tried) { if (!tried.add(c)) return }
        val file = File(File(ctx.filesDir, "logos").apply { mkdirs() }, "${c.name}.png")
        val bmp = withContext(Dispatchers.IO) {
            if (!file.exists() || file.length() == 0L) runCatching { download(domain, file) }
            runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        }
        if (bmp != null && bmp.width >= 48) images[c] = bmp.asImageBitmap()
        else synchronized(tried) { tried.remove(c) } // on réessaiera au prochain affichage
    }

    private fun download(domain: String, file: File) {
        val c = URL("https://www.google.com/s2/favicons?domain=$domain&sz=128").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try {
            if (c.responseCode != 200) return
            val bytes = c.inputStream.readBytes()
            val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            // Icône générique (petit globe) : pas de vrai logo pour ce site
            if (b.width < 48) return
            file.writeBytes(bytes)
        } finally {
            c.disconnect()
        }
    }
}
