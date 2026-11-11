package com.distractionmanager.manager.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.manager.R

/** Draws a local image from aggregate data. App keys are resolved to labels and never drawn. */
internal fun renderWeeklyShareCardBitmap(
    context: Context,
    card: WeeklyShareCard,
    appName: String,
    downloadLink: String,
    resolveAppLabel: (String) -> String?,
): Bitmap {
    val content = formatWeeklyShareCard(context, card, resolveAppLabel)
    val locale = context.resources.configuration.locales[0]
    val direction =
        if (TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL) {
            TextDirectionHeuristics.FIRSTSTRONG_RTL
        } else {
            TextDirectionHeuristics.FIRSTSTRONG_LTR
        }

    val rows =
        buildList {
            var top = PADDING

            fun addText(
                text: String,
                size: Float,
                gap: Int = 10,
                color: Int = INK,
                bold: Boolean = false,
                maxLines: Int = 2,
            ) {
                val paint =
                    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = size
                        this.color = color
                        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        textLocale = locale
                    }
                val layout =
                    StaticLayout.Builder
                        .obtain(text, 0, text.length, paint, WIDTH - PADDING * 2)
                        .setTextDirection(direction)
                        .setMaxLines(maxLines)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .build()
                top += gap
                add(PlacedText(layout, top))
                top += layout.height
            }

            addText(appName, size = 62f, gap = 0, bold = true)
            addText(content.dateRange, size = 34f, color = MUTED)
            addText(context.getString(R.string.weekly_card_held_label), size = 34f, gap = 48, color = MUTED)
            addText(content.heldCount, size = 76f, color = ACCENT, bold = true)
            content.heldCoverage?.let { addText(it, size = 30f, color = MUTED) }

            if (content.leadingAppLabels.isNotEmpty() || content.additionalAppLabel != null) {
                addText(context.getString(R.string.weekly_card_top_apps_label), size = 34f, gap = 36, color = MUTED)
                content.leadingAppLabels.forEach { addText(it, size = 40f, bold = true) }
                content.additionalAppLabel?.let { addText(it, size = 30f, color = MUTED) }
            }

            addText(context.getString(R.string.weekly_card_screen_time_label), size = 34f, gap = 36, color = MUTED)
            addText(content.screenTime, size = 50f, bold = true)
            content.screenTimeDetail?.let { addText(it, size = 30f, color = MUTED) }
            addText(downloadLink, size = 30f, gap = 48, color = ACCENT, maxLines = Int.MAX_VALUE)
        }

    val last = rows.last()
    val bitmap = Bitmap.createBitmap(WIDTH, last.top + last.layout.height + PADDING, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(BACKGROUND)
    for ((layout, top) in rows) {
        canvas.save()
        canvas.translate(PADDING.toFloat(), top.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
    return bitmap
}

private data class PlacedText(
    val layout: StaticLayout,
    val top: Int,
)

private const val WIDTH = 1080
private const val PADDING = 76
private val BACKGROUND = 0xFFF0F5ED.toInt()
private val INK = 0xFF17291F.toInt()
private val MUTED = 0xFF44564C.toInt()
private val ACCENT = 0xFF245B46.toInt()
