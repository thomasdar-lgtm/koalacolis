package com.koala.colis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExtractTest {
    @Test
    fun jsonFacon_laPoste() {
        val j = """{"shipment":{"idShip":"6A12345678901","event":[
            {"code":"DR1","label":"Votre colis est pris en charge par La Poste","date":"2026-12-05T10:12:00+01:00"},
            {"code":"ET1","label":"Votre colis est en cours d'acheminement.","date":"2026-12-05T20:00:00+01:00"},
            {"code":"DI1","label":"Votre colis est livré.","date":"2026-12-07T11:30:00+01:00"}]}}"""
        val noise = """{"events":[{"name":"page_view","time":1765100000000}],"user":{"id":"abc"}}"""
        val r = Extract.run(listOf(noise, j), "", "6A12345678901")
        assertEquals(St.DELIVERED, r.status)
        assertEquals(3, r.events.size)
        assertEquals("Votre colis est livré.", r.events.first().label)
    }

    @Test
    fun jsonFacon_mondialRelay_dateEtHeureSeparees() {
        val j = """{"Expedition":"12345678","Evenements":[
            {"Date":"05/12/2026","Heure":"08:00","Libelle":"Colis pris en charge par Mondial Relay"},
            {"Date":"06/12/2026","Heure":"14:32","Libelle":"Colis disponible au Point Relais","Lieu":"DAX"}]}"""
        val r = Extract.run(listOf(j), "", "12345678")
        assertEquals(St.PICKUP, r.status)
        val e = r.events.first()
        assertEquals("DAX", e.place)
        val c = Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris")).apply { timeInMillis = e.t }
        assertEquals(14, c.get(Calendar.HOUR_OF_DAY)); assertEquals(32, c.get(Calendar.MINUTE))
    }

    @Test
    fun jsonImbrique_statutObjetEtEpoch() {
        val j = """{"data":{"parcel":{"history":[
            {"timestamp":1765011600,"status":{"code":"T","description":"Colis en transit vers le centre de tri"},"location":{"city":"Bordeaux"}},
            {"timestamp":1765098000,"status":{"code":"O","description":"Colis en cours de livraison"},"location":{"city":"Dax"}}]}}}"""
        val r = Extract.run(listOf(j), "", "14 chiffres")
        assertEquals(St.OUT, r.status)
        assertEquals("Dax", r.events.first().place)
    }

    @Test
    fun texteSeul() {
        val t = """Accueil
            Suivre un colis
            12345678901234
            07/12/2026 09:15
            Votre colis est en cours de livraison
            06/12/2026 18:00
            Colis arrivé sur le site de livraison
            Votre colis est livré mais vous ne l'avez pas reçu ?""".trimIndent()
        val r = Extract.run(emptyList(), t, "12345678901234")
        assertEquals(St.OUT, r.status)
        assertEquals(2, r.events.size)
    }


    @Test
    fun texteSansDates() {
        val t = "Mon compte\nNuméro 6A12345678901\nVotre colis est disponible dans votre bureau de poste\nUne question ?"
        assertEquals(St.PICKUP, Extract.run(emptyList(), t, "6A12345678901").status)
        assertEquals(St.UNKNOWN, Extract.run(emptyList(), "Accueil\nContact", "6A12345678901").status)
    }

    @Test
    fun upsEtiquetteSeulement() {
        // Réponse réelle d'UPS (07/12) : étiquette créée, colis pas encore remis ; étapes futures sans date
        val j = """{"trackDetails":[{"trackingNumber":"1Z001A5V0423487145","packageStatus":"Envoi pr&#234;t pour UPS",
            "milestones":[{"isCurrent":true,"date":"07/12/2026","time":"0:37","location":"France","name":"Label Created","nameKey":"cms.stapp.orderReceived"},
            {"isCurrent":false,"date":"","time":"","location":"","name":"We have your Package","nameKey":"cms.stapp.weHaveYourPkg"},
            {"isCurrent":false,"date":"","time":"","location":"","name":"On the Way","nameKey":"cms.stapp.inTransit"}],
            "shipmentProgressActivities":[{"date":"07/12/2026","time":"0:37","location":"France","activityScan":"Envoi pr&#234;t pour UPS"}]}]}"""
        val r = Extract.run(listOf(j), "", "1Z001A5V0423487145")
        assertEquals(St.INFO, r.status)
        assertEquals("Envoi prêt pour UPS", r.events.first().label)
        // Libellé inconnu seul : annoncé, pas « en transit »
        assertEquals(St.INFO, Extract.statusOfEvents(listOf(Ev(0, "Xyz abc"))))
    }

    @Test
    fun chronopostEnPreparation() {
        // Texte réel de la page Chronopost (07/12) : bordereau Vinted juste créé
        val t = "Continuer sans accepter →\nCe site web utilise des cookies\nSuivez\nvotre colis\n" +
            "Colis en cours de préparation chez l'expéditeur\nlundi 07/12/2026 à 08:36\nS'abonner au suivi de l'envoi\nQuelques astuces\nLes étapes de ma livraison"
        val r = Extract.run(emptyList(), t, "XW694355721TS")
        assertEquals(St.INFO, r.status)
        assertEquals(1, r.events.size)
        assertEquals("Colis en cours de préparation chez l'expéditeur", r.events.first().label)
    }

    @Test
    fun mondialRelayIntrouvable() {
        // Réponses réelles de Mondial Relay (07/12) : numéro inconnu, page pleine de publicités
        val api = """{"status":[{"state":"warn","message":"Il n'existe pas de colis pour ces critères de recherche"}]}"""
        val t = "Suivez et envoyez tous vos colis avec l'app!\nNous n’avons identifié aucun colis portant ce numéro de suivi\n" +
            "Envoyez vos colis facilement et rapidement en Lockers\nLe responsable du traitement de vos données"
        val r = Extract.run(listOf(api), t, "24965854078")
        assertEquals(St.UNKNOWN, r.status)
        assertEquals("introuvable", r.source)
        // Page sans le numéro ni message : on ne devine plus rien dans les menus
        assertEquals(St.UNKNOWN, Extract.run(emptyList(), "Envoi de colis\nDevenir Transporteur\nColis en transit partout en Europe", "24965854078").status)
    }

    @Test
    fun chronopostTableau() {
        // Page Chronopost (07/12) : seule la date estimée est visible, l'historique est dans un tableau replié
        val t = "Suivez\nvotre colis\nDate de livraison estimée\n12/12/2026 de 08:00 à 18:00\nLes étapes de ma livraison"
        val dom = "Date ¦ Lieu ¦ Étape\n" +
            "lundi 07/12/2026 ¦ 14:05 ¦ Dax ¦ Colis remis à Chronopost par l'expéditeur\n" +
            "lundi 07/12/2026 ¦ 08:36 ¦ Colis en cours de préparation chez l&#x27;expéditeur"
        val r = Extract.run(emptyList(), t, "XW694355721TS", dom)
        assertEquals("tableau", r.source)
        assertEquals(2, r.events.size)
        assertEquals(St.TAKEN, r.status)
        assertEquals("Dax", r.events.first().place)
        assertEquals("Colis en cours de préparation chez l'expéditeur", r.events[1].label)
        // Même tableau glissé en HTML dans la réponse JSON de la page
        val json = "{\"tab\":\"<table><tr><td>lundi 07/12/2026<br/>14:05</td><td>Dax<br/>Colis remis à Chronopost par l&#x27;expéditeur</td></tr></table>\",\"lt\":\"XW694355721TS\"}"
        val r2 = Extract.run(listOf(json), t, "XW694355721TS")
        assertEquals(St.TAKEN, r2.status)
        assertEquals("Dax", r2.events.first().place)
    }

    @Test
    fun livraisonPrevue() {
        val futur = java.util.Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris")).apply { add(java.util.Calendar.DAY_OF_YEAR, 4) }
        val jj = "%02d/%02d/%d".format(futur.get(java.util.Calendar.DAY_OF_MONTH), futur.get(java.util.Calendar.MONTH) + 1, futur.get(java.util.Calendar.YEAR))
        // Texte Chronopost réel (07/12) : « Date de livraison estimée » puis la date sur la ligne suivante
        val t = "Suivez\nvotre colis\nDate de livraison estimée\n$jj de 08:00 à 18:00\nLes étapes de ma livraison"
        val dom = "lundi 07/12/2026 ¦ 08:36 ¦ Colis en cours de préparation chez l'expéditeur"
        val r = Extract.run(emptyList(), t, "XW694355721TS", dom)
        val c = java.util.Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris")).apply { timeInMillis = r.eta }
        assertEquals(futur.get(java.util.Calendar.DAY_OF_YEAR), c.get(java.util.Calendar.DAY_OF_YEAR))
        // Clé JSON (format courant chez les transporteurs)
        val iso = "%d-%02d-%02d".format(futur.get(java.util.Calendar.YEAR), futur.get(java.util.Calendar.MONTH) + 1, futur.get(java.util.Calendar.DAY_OF_MONTH))
        val j = """{"tracking":"1Z001A5V0423487145","estimatedDeliveryDate":"$iso","events":[{"date":"2026-12-07T10:00:00Z","label":"Colis pris en charge"},{"date":"2026-12-07T12:00:00Z","label":"En transit"}]}"""
        assertTrue(Extract.run(listOf(j), "", "1Z001A5V0423487145").eta > 0)
        // Date passée ignorée, colis livré sans date prévue
        assertEquals(0L, Extract.run(emptyList(), "Livraison estimée\n01/01/2020", "X").eta)
    }

    @Test
    fun glsCodesEtTexte() {
        // Réponse et page réelles GLS (08/12) : la réponse ne contient que des codes, l'historique lisible est dans la page
        val j = """{"colis":{"trackid":"ZMZE9RQU","statutColis":"LIL"},"evenements":[
            {"typeEvenement":"INF","datereference":"2026-11-24 09:27:00.0","statutEvenement":"LIL"},
            {"typeEvenement":"LIV","datereference":"2026-11-24 09:26:32.0","statutEvenement":"LTL"},
            {"typeEvenement":"TRV","datereference":"2026-11-24 07:55:49.0","statutEvenement":"TRV"},
            {"typeEvenement":"CON","datereference":"2026-11-19 16:45:55.0","statutEvenement":"CON"}]}"""
        val t = "Votre colis a été déposé à l'endroit demandé\nVotre colis est livré\nColis livré le\n24/11/2026\nColis\nZMZE9RQU\nHistorique\n" +
            "24/11/2026  09:27\nLivraison en lieu sûr\n24/11/2026  07:55\nColis en cours de livraison\n24/11/2026  07:08\nColis réceptionné en agence de livraison\n" +
            "24/11/2026  00:00\nColis en cours d'acheminement\n23/11/2026  10:44\nColis expédié\n19/11/2026  16:45\nColis bientôt disponible sur notre réseau\nGLS France"
        val r = Extract.run(listOf(j), t, "ZMZE9RQU")
        assertEquals(St.DELIVERED, r.status)
        assertEquals(6, r.events.size)
        assertEquals("Livraison en lieu sûr", r.events.first().label)
        assertEquals(St.INFO, Extract.statusOf("Colis bientôt disponible sur notre réseau"))
    }

    @Test
    fun dpdCloudflare() {
        // Page réelle DPD (08/12) : vérification anti-robots à la place du suivi
        val t = "trace.dpd.fr\nVérification de sécurité en cours\nCe site utilise un service de sécurité pour se protéger contre les bots malveillants.\nRay ID: a66acbff2c8cd0a2\nPerformances et sécurité par Cloudflare"
        val r = Extract.run(emptyList(), t, "10684001931405")
        assertEquals("bloque", r.source)
        assertEquals(St.UNKNOWN, r.status)
    }

    @Test
    fun menusIgnores() {
        // Page réelle du suivi universel (08/12) : aucun résultat, seulement des menus sous le numéro
        val t = "Suivi des colis et des livraisons\n1068400193140533645871187\nTrack any package, freight and shipment\n" +
            "Having bought in the online store always want to know where the package is now?\nTo find out where your parcel is\n" +
            "What is a tracking number?\nTracking eBay order\nDelivery time\nSUIVI\nSuivi USPS\nSuivi du fret\nHub de fret maritime\nColis bloqué en transit"
        assertEquals(St.UNKNOWN, Extract.run(emptyList(), t, "10684001931405").status)
    }

    @Test
    fun amazonCommande() {
        val t = "Détails de la commande\nCommandé le 8 décembre 2026\nCommande n° 402-1234567-7654321\nAdresse de livraison\nThomas\n" +
            "Mode de paiement\nVisa\nRécapitulatif de la commande\nArticles : 24,99 €\nLivré le 10 décembre\nVotre colis a été remis au destinataire\nSuivre le colis"
        assertEquals(St.DELIVERED, Extract.run(emptyList(), t, "40212345677654321").status)
        val login = "Amazon.fr\nS'identifier\nAdresse e-mail ou numéro de téléphone portable\nContinuer"
        assertEquals("connexion", Extract.run(emptyList(), login, "40212345677654321").source)
    }

    @Test
    fun amazonListeDesCommandes() {
        // Page réelle (11/12) : le n° FR3298814030 n'est pas un n° de commande, Amazon affiche toute la liste
        val t = "Vos commandes\nTrois derniers mois\nArrive aujourd'hui dans la tranche horaire suivante : 17:30 - 19:30\n" +
            "Livraison prévue 15 décembre - 16 décembre\nArrive le dimanche\nDIGITUS Câble LAN Cat 6A\nLivré : 22 novembre\nLivré : 5 novembre"
        val r = Extract.run(emptyList(), t, "FR3298814030", strict = true)
        assertEquals(St.UNKNOWN, r.status); assertEquals(0, r.events.size); assertEquals(0L, r.eta)
        assertEquals(Carrier.AMAZON, Carrier.detect("FR3298814030").first())
        assertTrue(Carrier.AMAZON.url("FR3298814030").startsWith("https://track.amazon.fr/tracking/FR3298814030"))
    }

    @Test
    fun libelles() {
        assertEquals(St.TRANSIT, Extract.statusOf("Votre colis sera livré demain"))
        assertEquals(St.ISSUE, Extract.statusOf("Votre colis n'a pas pu être livré"))
        assertEquals(St.ISSUE, Extract.statusOf("Avis de passage déposé"))
        assertEquals(St.DELIVERED, Extract.statusOf("Colis livré au destinataire"))
        assertEquals(St.DELIVERED, Extract.statusOf("Votre colis a été récupéré par son destinataire"))
        assertEquals(St.INFO, Extract.statusOf("Colis en attente de prise en charge"))
        assertEquals(St.TAKEN, Extract.statusOf("Colis déposé en Point Relais par l'expéditeur"))
        assertEquals(St.OUT, Extract.statusOf("Out for delivery"))
        assertNull(Extract.statusOf("Mentions légales"))
    }

    @Test
    fun dates() {
        val c = Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris"))
        c.timeInMillis = Extract.parseDate("lundi 7 décembre 2026 à 14h32")!!
        assertEquals(7, c.get(Calendar.DAY_OF_MONTH)); assertEquals(11, c.get(Calendar.MONTH)); assertEquals(14, c.get(Calendar.HOUR_OF_DAY))
        c.timeInMillis = Extract.parseDate("2026-12-07T10:00:00Z")!!
        assertEquals(11, c.get(Calendar.HOUR_OF_DAY))
        assertNotNull(Extract.parseDate("07.12.2026"))
        assertNull(Extract.parseDate("Colis en transit"))
    }

    @Test
    fun fedexEtapes() {
        // Historique réel FedEx (17/12/2026), du plus récent au plus ancien
        val ev = listOf(
            "Dans véhicule FedEx pour livraison", "Au bureau FedEx local", "Enlevé", "En cours d'acheminement", "Enlevé",
            "Informations concernant l'envoi fournies à FedEx",
        ).map { Ev(0L, it, "") }
        assertEquals(St.OUT, Extract.statusOfEvents(ev))
        assertEquals(St.TRANSIT, Extract.statusOf("Au bureau FedEx local"))
        assertEquals(St.TAKEN, Extract.statusOf("Enlevé"))
        assertEquals(St.PICKUP, Extract.statusOf("Prêt pour enlèvement"))
    }

    @Test
    fun colisPriveDeposeBientotEnRelais() {
        // Historique réel Colis Privé (17/12/2026), du plus récent au plus ancien
        val ev = listOf(
            "Votre colis va être prochainement déposé en Point Relais. le 17/12/2026",
            "Votre colis est en cours de distribution par le livreur",
            "Votre colis est arrivé sur notre agence régionale de distribution.",
            "Votre colis est pris en charge par Colis Privé. Il va être expédié vers notre agence régionale de distribution.",
            "Votre colis est en cours de préparation par l'expéditeur. Il nous sera confié prochainement.",
        ).map { Ev(0L, it, "") }
        assertEquals(St.OUT, Extract.statusOfEvents(ev))
        assertEquals(St.PICKUP, Extract.statusOf("Votre colis a été déposé en Point Relais, il est disponible"))
    }

    @Test
    fun colisPriveRelaisComplet() {
        // Lignes réelles du tableau Colis Privé (diagnostic du 23/12/2026)
        assertEquals(St.DELIVERED, Extract.statusOf("Votre colis vous a été remis au relais"))
        assertEquals(St.PICKUP, Extract.statusOf("Votre colis vous attend au relais"))
        assertEquals(St.ISSUE, Extract.statusOf("Nous n'avons pas pu livrer votre colis, il sera présenté dans les meilleurs délais"))
        assertEquals(St.ISSUE, Extract.statusOf("Nous avons tenté de livrer votre colis."))
        assertNull(Extract.statusOf("Mardi"))
    }
}
