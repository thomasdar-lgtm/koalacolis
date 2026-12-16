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
        Carrier.FEDEX to "fedex.com",
        Carrier.COLISPRIVE to "colisprive.com",
        Carrier.AMAZON to "amazon.fr",
    )
    /** Page Wikipédia (anglaise) dont Wikidata fournit le logo officiel en grand. */
    private val wiki = mapOf(Carrier.UPS to "United_Parcel_Service")
    /** Changer le numéro force le re-téléchargement d'un logo déjà gardé. */
    private val rev = mapOf(Carrier.UPS to 2)
    val images = mutableStateMapOf<Carrier, ImageBitmap>()
    private val tried = mutableSetOf<Carrier>()

    fun fileFor(ctx: Context, c: Carrier) = File(File(ctx.filesDir, "logos").apply { mkdirs() }, c.name + (rev[c]?.let { "-$it" } ?: "") + ".png")

    suspend fun ensure(ctx: Context, c: Carrier) {
        if (images.containsKey(c)) return
        val domain = domains[c] ?: return
        synchronized(tried) { if (!tried.add(c)) return }
        val file = fileFor(ctx, c)
        val bmp = withContext(Dispatchers.IO) {
            if (!file.exists() || file.length() == 0L) {
                wiki[c]?.let { t -> runCatching { wikiLogo(t, file) } }
                if (!file.exists()) runCatching { download(domain, file) }
            }
            runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        }
        if (bmp != null && bmp.width >= 32) {
            images[c] = bmp.asImageBitmap()
            runCatching { ParcelWidget.updateAll(ctx.applicationContext) }
        }
        else synchronized(tried) { tried.remove(c) } // on réessaiera au prochain affichage
    }

    /** Plusieurs sources d'icônes, on garde la plus grande (certains sites n'en donnent qu'une petite à Google). */
    private fun download(domain: String, file: File) {
        val sources = listOf(
            "https://www.google.com/s2/favicons?domain=$domain&sz=128",
            "https://www.google.com/s2/favicons?domain=www.$domain&sz=128",
            "https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=https://www.$domain&size=128",
            "https://www.$domain/apple-touch-icon.png",
            "https://icons.duckduckgo.com/ip3/www.$domain.ico",
            "https://icons.duckduckgo.com/ip3/$domain.ico",
        )
        var best: ByteArray? = null
        var bestW = 0
        for (u in sources) {
            val bytes = runCatching { get(u) }.getOrNull() ?: continue
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth > bestW) { bestW = o.outWidth; best = bytes }
            if (bestW >= 96) break
        }
        // En dessous de 32 px c'est l'icône générique (petit globe) : pas de vrai logo
        if (best != null && bestW >= 32) file.writeBytes(best)
    }

    /** Logo déclaré sur Wikidata (propriété P154), rendu en PNG 256 px par Wikimedia. */
    private fun wikiLogo(title: String, file: File) {
        val api = "https://www.wikidata.org/w/api.php?action=wbgetentities&sites=enwiki&titles=$title&props=claims&format=json"
        val json = org.json.JSONObject(String(get(api) ?: return))
        val ents = json.getJSONObject("entities")
        val ent = ents.getJSONObject(ents.keys().next())
        val name = ent.getJSONObject("claims").getJSONArray("P154").getJSONObject(0)
            .getJSONObject("mainsnak").getJSONObject("datavalue").getString("value")
        val png = get("https://commons.wikimedia.org/wiki/Special:FilePath/" + android.net.Uri.encode(name.replace(' ', '_')) + "?width=256") ?: return
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(png, 0, png.size, o)
        if (o.outWidth >= 96) file.writeBytes(png)
    }

    private fun get(u: String): ByteArray? {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        // Wikimedia demande un nom d'appli ; les sites d'icônes acceptent aussi celui-ci
        c.setRequestProperty("User-Agent", "Koalacolis/${BuildConfig.VERSION_NAME} (Android; usage personnel)")
        return try { if (c.responseCode == 200) c.inputStream.readBytes() else null } finally { c.disconnect() }
    }
}
