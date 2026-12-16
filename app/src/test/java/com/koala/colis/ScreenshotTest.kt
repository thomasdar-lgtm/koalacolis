package com.koala.colis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Captures de contrôle des écrans (téléphone type S25), avec des colis d'exemple. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTest {
    private val h = 3_600_000L

    private fun seed(): List<Parcel> {
        Store.init(ApplicationProvider.getApplicationContext())
        val now = System.currentTimeMillis()
        val list = listOf(
            Parcel(number = "12345678", carrier = Carrier.MONDIAL, name = "Booster Écarlate et Violet", outgoing = false, postcode = "40465",
                status = St.PICKUP, lastCheck = now - h / 3, events = listOf(
                    Ev(now - 2 * h, "Colis disponible au Point Relais", "PONTONX-SUR-L'ADOUR"),
                    Ev(now - 20 * h, "Colis en cours d'acheminement vers le Point Relais", "Agence de Mont-de-Marsan"),
                    Ev(now - 40 * h, "Colis pris en charge par Mondial Relay"),
                    Ev(now - 50 * h, "Colis déposé en Point Relais par l'expéditeur", "Toulouse"),
                )),
            Parcel(number = "6A12345678901", carrier = Carrier.LAPOSTE, name = "Pièces autoradio Golf", outgoing = false,
                status = St.OUT, lastCheck = now - h, events = listOf(Ev(now - 3 * h, "Votre colis est en cours de livraison", "Dax"))),
            Parcel(number = "1Z999AA10123456784", carrier = Carrier.UPS, name = "", outgoing = false, status = St.TRANSIT, eta = now + 50 * h,
                events = listOf(Ev(now - 30 * h, "Départ du centre de tri", "Paris"))),
            Parcel(number = "25012345678901", carrier = Carrier.DPD, name = "Fourmilière", outgoing = false, status = St.UNKNOWN,
                lastError = "Suivi introuvable sur la page officielle"),
            Parcel(number = "6A99999999999", carrier = Carrier.LAPOSTE, name = "Lunettes", outgoing = false, status = St.DELIVERED,
                events = listOf(Ev(now - 80 * h, "Votre colis est livré"))),
            Parcel(number = "87654321", carrier = Carrier.MONDIAL, name = "Lot Dracaufeu pour Julie", outgoing = true, status = St.TAKEN,
                events = listOf(Ev(now - 5 * h, "Colis pris en charge par Mondial Relay"))),
        )
        Store.setAll(list)
        return list
    }

    private fun shoot(name: String, setup: (MainActivity) -> Unit = {}) {
        val sc = ActivityScenario.launch(MainActivity::class.java)
        sc.onActivity { setup(it) }
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150)); Thread.sleep(150) }
        sc.onActivity { a ->
            val v = a.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            v.draw(canvas)
            // Fenêtres par-dessus (menu du bas, fenêtres de dialogue) : dessinées à leur place
            val r = runCatching {
                val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
                val f = g.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
                @Suppress("UNCHECKED_CAST")
                (f.get(g) as List<android.view.View>).filter { it !== v && it.width > 0 }.forEach { w ->
                    val loc = IntArray(2); w.getLocationOnScreen(loc)
                    println("SHOT $name fenêtre ${w.javaClass.name} ${w.width}x${w.height} @${loc.toList()}")
                    canvas.save(); canvas.translate(loc[0].toFloat(), loc[1].toFloat()); w.draw(canvas); canvas.restore()
                }
                println("SHOT $name vues=${(f.get(g) as List<*>).size}")
            }
            r.exceptionOrNull()?.let { println("SHOT $name erreur $it") }
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let { d ->
                println("SHOT $name dialogue ${d.width}x${d.height}")
                val loc = IntArray(2); d.getLocationOnScreen(loc)
                canvas.save(); canvas.translate(loc[0].toFloat(), loc[1].toFloat()); d.draw(canvas); canvas.restore()
            }
            val dir = File("build/shots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        sc.close()
    }

    @Test
    fun accueil() { seed(); shoot("1-accueil") }

    @Test
    fun reglages() { seed(); SheetPreview.inline = true; try { shoot("9-reglages") { it.app.menu = true } } finally { SheetPreview.inline = false } }

    @Test
    fun envoyes() { seed(); shoot("2-envoyes") { it.app.tab = 1 } }

    @Test
    fun vide() {
        Store.init(ApplicationProvider.getApplicationContext()); Store.setAll(emptyList())
        shoot("3-vide")
    }

    @Test
    fun fiche() { val l = seed(); shoot("4-fiche") { it.app.screen = Screen.Detail(l[0].id) } }

    @Test
    fun detection() {
        seed()
        Suggestions.init(ApplicationProvider.getApplicationContext())
        Suggestions.offer(Suggestion("6A11122233344", null, "", false, "com.google.android.apps.messaging", "Colissimo : votre colis 6A11122233344 sera livré demain", title = "Colissimo"))
        Suggestions.offer(Suggestion("11223344", Carrier.MONDIAL, "40465", true, "fr.vinted", "Tu as vendu un article ! Envoie le colis avec Mondial Relay"))
        shoot("6-detection")
    }

    @Test
    fun widget() {
        seed()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val v = ParcelWidget.build(ctx).apply(ctx, android.widget.FrameLayout(ctx))
        val w = (360 * 3); val h = (190 * 3)
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(android.graphics.Color.rgb(60, 90, 70)); v.draw(this) }
        File("build/shots").mkdirs()
        File("build/shots/7-widget.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun lienPokoalashop() {
        seed()
        var draft: Draft? = null
        shoot("8-lien-pks") {
            it.app.handleIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("koalacolis://ajout?nom=Lot%20Dracaufeu%20pour%20Julie&envoi=1")))
            draft = (it.app.screen as? Screen.Edit)?.draft
        }
        org.junit.Assert.assertEquals("Lot Dracaufeu pour Julie", draft?.name)
        org.junit.Assert.assertEquals(true, draft?.outgoing)
        // Envoi : code postal jamais prérempli (celui de l'acheteur)
        org.junit.Assert.assertEquals("", draft?.postcode)
    }

    @Test
    fun notificationColisRepere() {
        val l = seed()
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Suggestions.init(ctx)
        Suggestions.offer(Suggestion("6A77777777777", null, "", false, "com.google.android.gm", "Colissimo 6A77777777777"))
        val app = AppState(ctx, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        // On était sur la fiche d'un autre colis
        app.screen = Screen.Detail(l[0].id)
        app.handleIntent(android.content.Intent().putExtra(NotifWatcher.EXTRA_SUGGEST, "6A77777777777"))
        org.junit.Assert.assertEquals("6A77777777777", (app.screen as Screen.Edit).draft.number)
        // Colis déjà ajouté entre-temps : sa fiche s'ouvre
        app.screen = Screen.Detail(l[0].id)
        app.handleIntent(android.content.Intent().putExtra(NotifWatcher.EXTRA_SUGGEST, l[1].number))
        org.junit.Assert.assertEquals(Screen.Detail(l[1].id), app.screen)
    }

    @Test
    fun ajout() { seed(); shoot("5-ajout") { it.app.screen = Screen.Edit(Draft(number = "12345678", postcode = "40465")) } }
}
