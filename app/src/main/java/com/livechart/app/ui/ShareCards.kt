package com.livechart.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.livechart.app.data.safely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One row of a share card: a label on the left and its value, optionally coloured. */
data class CardRow(val label: String, val value: String, val color: Int? = null)

/** A big tile in the card's grid, e.g. a berth "B2 17" with "Lower · whole way". */
data class CardTile(val big: String, val small: String, val color: Int)

/** What a share card shows. Drawn as a 1080 px wide PNG with the app's blue-to-teal header. */
data class ShareCard(
    val title: String,
    val subtitle: String,
    /** Coloured pill under the title, e.g. "21 min late". */
    val badge: Pair<String, Int>? = null,
    val headline: String? = null,
    val rows: List<CardRow> = emptyList(),
    val tiles: List<CardTile> = emptyList(),
    /** Plain lines in a soft box (for example the request to the TTE in English and Hindi). */
    val note: String? = null,
    val footer: String = Lang.t(Lang.hindiNow, "Livechart · public Indian Railways data"),
)

object ShareCards {
    private const val W = 1080
    private const val PAD = 56f

    private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.1f).build()

    fun render(c: ShareCard): Bitmap {
        val inner = (W - PAD * 2).toInt()
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 54f; typeface = Typeface.DEFAULT_BOLD }
        val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = 36f }
        val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF172033.toInt(); textSize = 46f; typeface = Typeface.DEFAULT_BOLD }
        val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5B6478.toInt(); textSize = 34f }
        val value = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF172033.toInt(); textSize = 38f; typeface = Typeface.DEFAULT_BOLD }
        val noteP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF172033.toInt(); textSize = 36f }
        val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A93A6.toInt(); textSize = 28f }

        val tl = layout(c.title, title, inner)
        val sl = layout(c.subtitle, sub, inner)
        val headerH = PAD + tl.height + 14 + sl.height + (if (c.badge != null) 86 else 0) + PAD
        val hl = c.headline?.let { layout(it, head, inner) }
        val rowLayouts = c.rows.map { r -> layout(r.value, value.apply { }, (inner * 0.62f).toInt()) }
        val rowsH = rowLayouts.sumOf { maxOf(it.height, 44) + 30 }
        val cols = 3
        val tileW = (inner - 24 * (cols - 1)) / cols
        val tileH = 150
        val tilesH = if (c.tiles.isEmpty()) 0 else ((c.tiles.size + cols - 1) / cols) * (tileH + 24)
        val nl = c.note?.let { layout(it, noteP, inner - 56) }
        val bodyH = PAD + (hl?.height?.plus(36) ?: 0) + rowsH + tilesH + (nl?.height?.plus(76) ?: 0) + 70
        val h = (headerH + bodyH).toInt()

        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        cv.drawColor(0xFFF3F6FB.toInt())
        p.shader = LinearGradient(0f, 0f, W.toFloat(), 0f, intArrayOf(0xFF2443C4.toInt(), 0xFF1E6FD9.toInt(), 0xFF10A79B.toInt()), null, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, W.toFloat(), headerH, p)
        p.shader = null
        var y = PAD
        cv.save(); cv.translate(PAD, y); tl.draw(cv); cv.restore(); y += tl.height + 14
        cv.save(); cv.translate(PAD, y); sl.draw(cv); cv.restore(); y += sl.height
        c.badge?.let { (text, col) ->
            val bp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 34f; typeface = Typeface.DEFAULT_BOLD }
            val w = bp.measureText(text) + 44
            y += 26
            p.color = col
            cv.drawRoundRect(RectF(PAD, y, PAD + w, y + 58), 29f, 29f, p)
            cv.drawText(text, PAD + 22, y + 41, bp)
        }
        y = headerH + PAD
        // White body card.
        p.color = 0xFFFFFFFF.toInt()
        cv.drawRoundRect(RectF(PAD / 2, headerH - 24, W - PAD / 2, h - 60f), 36f, 36f, p)
        hl?.let { cv.save(); cv.translate(PAD, y); it.draw(cv); cv.restore(); y += it.height + 36 }
        c.rows.forEachIndexed { i, r ->
            val vl = rowLayouts[i]
            cv.drawText(r.label, PAD, y + 38, label)
            value.color = r.color ?: 0xFF172033.toInt()
            cv.save(); cv.translate(PAD + inner * 0.38f, y); vl.draw(cv); cv.restore()
            y += maxOf(vl.height, 44) + 30
        }
        if (c.tiles.isNotEmpty()) {
            val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 52f; typeface = Typeface.DEFAULT_BOLD; color = 0xFF172033.toInt() }
            val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f; color = 0xFF3A4252.toInt() }
            c.tiles.forEachIndexed { i, t ->
                val x = PAD + (i % cols) * (tileW + 24)
                val ty = y + (i / cols) * (tileH + 24)
                p.color = (t.color and 0x00FFFFFF) or 0x26000000
                cv.drawRoundRect(RectF(x, ty, x + tileW, ty + tileH), 24f, 24f, p)
                cv.drawText(t.big, x + 24, ty + 70, big)
                cv.drawText(t.small.take(28), x + 24, ty + 116, small)
            }
            y += tilesH
        }
        nl?.let {
            p.color = 0xFFEEF2FA.toInt()
            cv.drawRoundRect(RectF(PAD, y + 10, W - PAD, y + 10 + it.height + 56), 24f, 24f, p)
            cv.save(); cv.translate(PAD + 28, y + 38); it.draw(cv); cv.restore()
        }
        cv.drawText(c.footer, PAD, h - 20f, foot)
        return bmp
    }

    /**
     * Shares the card as a PNG, with `text` as the caption (WhatsApp shows both; apps that take only text get the text).
     * Falls back to text alone if the image cannot be made.
     */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    fun share(ctx: Context, card: ShareCard, text: String) {
        val app = ctx.applicationContext
        scope.launch {
            // Drawing and writing a 1080 px PNG takes a moment: done off the main thread, the bitmap freed after.
            val uri = withContext(Dispatchers.IO) {
                safely {
                    val dir = File(app.cacheDir, "share").apply { mkdirs() }
                    dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3600_000L) it.delete() }
                    val f = File(dir, "livechart-${System.currentTimeMillis()}.png")
                    val bmp = render(card)
                    try { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } finally { bmp.recycle() }
                    FileProvider.getUriForFile(app, app.packageName + ".share", f)
                }.getOrNull()
            }
            if (uri == null) { shareText(ctx, text); return@launch }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            safely { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { shareText(ctx, text) }
        }
    }
}

/** Badge colour for a delay in minutes. */
fun delayArgb(d: Int?): Int = when { d == null -> 0xFF5C6BC0.toInt(); d <= 5 -> 0xFF1E9E66.toInt(); d <= 30 -> 0xFFE08A00.toInt(); else -> 0xFFD64545.toInt() }
