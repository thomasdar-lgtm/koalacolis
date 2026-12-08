package com.koala.colis

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Diagnostics gardés automatiquement pour les lectures ratées ou douteuses (un fichier par colis, le plus récent).
 * Une lecture réussie efface celui du colis : le dossier ne contient que les problèmes en cours.
 */
object Diags {
    private fun dir(ctx: Context) = File(ctx.filesDir, "diags").apply { mkdirs() }

    fun doubtful(r: Extract.Result) = r.source !in setOf("json", "tableau") || r.events.isEmpty()

    fun record(ctx: Context, p: Parcel, text: String, r: Extract.Result?) {
        val f = File(dir(ctx), "${p.id}.txt")
        if (r != null && !doubtful(r)) { f.delete(); return }
        runCatching { f.writeText("### ${p.title} — ${p.carrier.label} ${p.number}\n$text\n") }
        // Pas plus de 30 colis gardés
        dir(ctx).listFiles()?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
    }

    fun count(ctx: Context) = dir(ctx).listFiles()?.size ?: 0

    fun share(ctx: Context) {
        val files = dir(ctx).listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.isEmpty()) return
        val out = File(File(ctx.cacheDir, "diags").apply { mkdirs() }, "Koalacolis_diagnostics.txt")
        out.writeText("Koalacolis ${BuildConfig.VERSION_NAME} — ${files.size} diagnostic(s)\n\n" + files.joinToString("\n\n") { it.readText() })
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", out)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Diagnostics Koalacolis").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Envoyer les diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun clear(ctx: Context) { dir(ctx).listFiles()?.forEach { it.delete() } }
}
