package com.smolkat.osrsmoneymaker.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/**
 * Stacked horizontal bar visualizing Output breakdown:
 * Net Profit (green) | GE Tax (amber) | Input Costs (slate/red).
 */
class ProfitBreakdownBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private var netValue: Long = 0L
    private var taxValue: Long = 0L
    private var inputValue: Long = 0L
    private var profitColor: Int = 0xFF34D399.toInt()
    private var taxColor: Int = 0xFFFBBF24.toInt()
    private var inputColor: Int = 0xFFF87171.toInt()
    private var trackColor: Int = 0xFF202430.toInt()

    fun setValues(
        net: Long,
        tax: Long,
        input: Long,
        profitColor: Int,
        taxColor: Int,
        inputColor: Int,
        trackColor: Int
    ) {
        this.netValue = net.coerceAtLeast(0L)
        this.taxValue = tax.coerceAtLeast(0L)
        this.inputValue = input.coerceAtLeast(0L)
        this.profitColor = profitColor
        this.taxColor = taxColor
        this.inputColor = inputColor
        this.trackColor = trackColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        if (w <= 0f || h <= 0f) return

        // Track
        paint.color = trackColor
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)

        val total = (netValue + taxValue + inputValue).toFloat()
        if (total <= 0f) return

        val netW = (netValue / total) * w
        val taxW = (taxValue / total) * w
        val inputW = (inputValue / total) * w

        // Draw left-to-right clipped inside rounded track using saveLayer/path
        val path = android.graphics.Path().apply {
            addRoundRect(rect, r, r, android.graphics.Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(path)

        var x = 0f
        if (netW > 0f) {
            paint.color = profitColor
            canvas.drawRect(x, 0f, x + netW, h, paint)
            x += netW
        }
        if (taxW > 0f) {
            paint.color = taxColor
            canvas.drawRect(x, 0f, x + taxW, h, paint)
            x += taxW
        }
        if (inputW > 0f) {
            paint.color = inputColor
            canvas.drawRect(x, 0f, x + inputW, h, paint)
        }
        canvas.restore()
    }
}

/**
 * Simple proportional horizontal progress meter (used for unlocked methods & recurring cooldowns).
 */
class ProgressPillBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var progress: Float = 0f
    private var fillColor: Int = 0xFFE5B33E.toInt()
    private var trackColor: Int = 0xFF202430.toInt()

    fun setState(progress: Float, fillColor: Int, trackColor: Int) {
        this.progress = progress.coerceIn(0f, 1f)
        this.fillColor = fillColor
        this.trackColor = trackColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        if (w <= 0f || h <= 0f) return
        paint.color = trackColor
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)
        if (progress > 0f) {
            val fw = (w * progress).coerceAtLeast(h)
            paint.color = fillColor
            rect.set(0f, 0f, fw.coerceAtMost(w), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

/**
 * Crisp circular Canvas skill emblem showing short OSRS skill label (e.g., SLY, RC, SAI).
 */
class SkillEmblemView(context: Context) : View(context) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private var label: String = "SKL"
    private var emblemColor: Int = 0xFFE5B33E.toInt()

    fun configure(shortName: String, colorHex: Int) {
        label = shortName
        emblemColor = colorHex
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = (minOf(width, height) / 2f) - 1f
        if (r <= 2f) return

        bgPaint.color = UiTheme.withAlpha(emblemColor, 0x36)
        canvas.drawCircle(cx, cy, r, bgPaint)

        ringPaint.color = UiTheme.withAlpha(emblemColor, 0xCC)
        ringPaint.strokeWidth = (r * 0.14f).coerceAtLeast(1.5f)
        canvas.drawCircle(cx, cy, r - ringPaint.strokeWidth / 2f, ringPaint)

        textPaint.color = 0xFFFFFFFF.toInt()
        textPaint.textSize = r * (if (label.length >= 3) 0.66f else 0.78f)
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, cx, baseline, textPaint)
    }
}
