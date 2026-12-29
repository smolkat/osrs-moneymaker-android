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

class BondRingView(context: Context) : View(context) {
    var progress: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }
    var trackColor: Int = 0xFF273445.toInt()
    var ringColor: Int = 0xFF34D399.toInt()
    var textColor: Int = 0xFFF3F4F8.toInt()
    var subTextColor: Int = 0xFF7B8294.toInt()
    var centerText: String = "0%"
        set(value) {
            field = value
            invalidate()
        }
    var subText: String = "of bond"
        set(value) {
            field = value
            invalidate()
        }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val stroke = size * 0.10f
        val pad = stroke * 0.7f
        rect.set(
            (width - size) / 2f + pad,
            (height - size) / 2f + pad,
            (width + size) / 2f - pad,
            (height + size) / 2f - pad
        )
        trackPaint.color = trackColor
        trackPaint.strokeWidth = stroke
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        arcPaint.color = ringColor
        arcPaint.strokeWidth = stroke
        val sweep = (progress * 360f).coerceAtLeast(if (progress > 0f) 4f else 0f)
        canvas.drawArc(rect, -90f, sweep, false, arcPaint)

        val cx = width / 2f
        val cy = height / 2f
        textPaint.color = textColor
        textPaint.textSize = size * 0.21f
        canvas.drawText(centerText, cx, cy + textPaint.textSize * 0.12f, textPaint)

        subPaint.color = subTextColor
        subPaint.textSize = size * 0.115f
        canvas.drawText(subText, cx, cy + textPaint.textSize * 0.12f + subPaint.textSize * 1.35f, subPaint)
    }
}

class BudgetBarView(context: Context) : View(context) {
    var primaryRatio: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }
    var secondaryRatio: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }
    var trackColor: Int = 0xFF273445.toInt()
    var primaryColor: Int = 0xFF34D399.toInt()
    var secondaryColor: Int = 0xFF38BDF8.toInt()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        paint.color = trackColor
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)

        val pW = w * primaryRatio
        val sW = w * secondaryRatio.coerceAtMost((1f - primaryRatio).coerceAtLeast(0f))

        if (pW + sW > 0f) {
            paint.color = secondaryColor
            rect.set(0f, 0f, (pW + sW).coerceAtLeast(h.coerceAtMost(w)), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
        if (pW > 0f) {
            paint.color = primaryColor
            rect.set(0f, 0f, pW.coerceAtLeast(h.coerceAtMost(w)), h)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

class BondPriceChartView(context: Context) : View(context) {
    var points: List<Double> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    var anomalyIndices: Set<Int> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var fairLow: Double = 0.0
    var fairHigh: Double = 0.0
    var lineColor: Int = 0xFF34D399.toInt()
    var bandColor: Int = 0x2234D399
    var gridColor: Int = 0x3394A3B8
    var anomalyColor: Int = 0xFFF87171.toInt()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val linePath = android.graphics.Path()
    private val areaPath = android.graphics.Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.size < 2) return
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        val padTop = 8f * d
        val padBottom = 8f * d
        val padX = 4f * d
        val usableW = maxOf(1f, w - padX * 2f)
        val usableH = maxOf(1f, h - padTop - padBottom)

        val rawMin = points.minOrNull() ?: 0.0
        val rawMax = points.maxOrNull() ?: 1.0
        val span = maxOf(1.0, rawMax - rawMin)
        val yMin = rawMin - span * 0.08
        val yMax = rawMax + span * 0.08
        val ySpan = maxOf(1.0, yMax - yMin)

        fun mapY(v: Double): Float {
            val norm = ((v - yMin) / ySpan).toFloat().coerceIn(0f, 1f)
            return padTop + usableH * (1f - norm)
        }

        if (fairLow > 0.0 && fairHigh >= fairLow) {
            bandPaint.color = bandColor
            canvas.drawRect(padX, mapY(fairHigh), w - padX, mapY(fairLow), bandPaint)
        }

        gridPaint.color = gridColor
        gridPaint.strokeWidth = 1f * d
        val midY = mapY((rawMin + rawMax) / 2.0)
        canvas.drawLine(padX, midY, w - padX, midY, gridPaint)

        linePath.reset()
        areaPath.reset()
        val stepX = usableW / (points.size - 1).toFloat()
        for (i in points.indices) {
            val x = padX + stepX * i
            val y = mapY(points[i])
            if (i == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, h - padBottom)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(padX + stepX * (points.size - 1), h - padBottom)
        areaPath.close()

        areaPaint.shader = android.graphics.LinearGradient(
            0f, padTop, 0f, h - padBottom,
            UiTheme.withAlpha(lineColor, 0x48),
            UiTheme.withAlpha(lineColor, 0x03),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawPath(areaPath, areaPaint)

        linePaint.color = lineColor
        linePaint.strokeWidth = 2.2f * d
        canvas.drawPath(linePath, linePaint)

        dotPaint.color = anomalyColor
        for (idx in anomalyIndices) {
            if (idx in points.indices) {
                canvas.drawCircle(padX + stepX * idx, mapY(points[idx]), 3.5f * d, dotPaint)
            }
        }

        val lastX = padX + stepX * (points.size - 1)
        val lastY = mapY(points.last())
        dotPaint.color = lineColor
        canvas.drawCircle(lastX, lastY, 4f * d, dotPaint)
    }
}
