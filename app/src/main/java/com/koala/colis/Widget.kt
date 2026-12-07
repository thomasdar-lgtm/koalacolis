package com.koala.colis

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb

/** Widget d'écran d'accueil : jusqu'à 4 colis en cours, les plus urgents d'abord. */
class ParcelWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Store.init(ctx)
        render(ctx, mgr, ids)
    }

    companion object {
        private val rows = listOf(R.id.row0, R.id.row1, R.id.row2, R.id.row3)
        private val logos = listOf(R.id.logo0, R.id.logo1, R.id.logo2, R.id.logo3)
        private val titles = listOf(R.id.title0, R.id.title1, R.id.title2, R.id.title3)
        private val statuses = listOf(R.id.status0, R.id.status1, R.id.status2, R.id.status3)

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ParcelWidget::class.java))
            if (ids.isNotEmpty()) render(ctx, mgr, ids)
        }

        private fun urgency(p: Parcel) = when (p.status) { St.PICKUP -> 0; St.OUT -> 1; St.ISSUE -> 2; else -> 3 }

        private fun render(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = mgr.updateAppWidget(ids, build(ctx))

        fun build(ctx: Context): RemoteViews {
            val list = Store.state.value.filter { !it.archived && !it.done }
                .sortedWith(compareBy<Parcel> { urgency(it) }.thenByDescending { it.lastTime })
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setOnClickPendingIntent(R.id.root, open(ctx, null))
            v.setTextViewText(R.id.count, if (list.isEmpty()) "" else "${list.size} en cours")
            v.setViewVisibility(R.id.empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
            rows.indices.forEach { i ->
                val p = list.getOrNull(i)
                if (p == null) { v.setViewVisibility(rows[i], View.GONE); return@forEach }
                v.setViewVisibility(rows[i], View.VISIBLE)
                v.setTextViewText(titles[i], (if (p.outgoing) "↑ " else "") + p.title)
                val dl = Pickup.deadline(p)
                val line = when {
                    dl != null && dl.daysLeft >= 0 -> "${p.status.label} · " + if (dl.daysLeft == 0) "dernier jour" else "encore ${dl.daysLeft} j"
                    else -> p.status.label + (p.events.firstOrNull()?.let { " · ${ago(it.t)}" } ?: "")
                }
                v.setTextViewText(statuses[i], line)
                v.setTextColor(statuses[i], (if (dl != null && dl.daysLeft <= 1) Red else p.status.color).toArgb())
                val f = Logos.fileFor(ctx, p.carrier)
                val bmp = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() else null
                if (bmp != null) v.setImageViewBitmap(logos[i], bmp) else v.setImageViewResource(logos[i], R.drawable.ic_notif_dark)
                v.setOnClickPendingIntent(rows[i], open(ctx, p.id))
            }
            return v
        }

        private fun open(ctx: Context, id: String?): PendingIntent = PendingIntent.getActivity(
            ctx, id?.hashCode() ?: 0,
            Intent(ctx, MainActivity::class.java).apply { if (id != null) putExtra(Notif.EXTRA, id) }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
