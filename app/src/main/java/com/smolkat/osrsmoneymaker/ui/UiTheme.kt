package com.smolkat.osrsmoneymaker.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.smolkat.osrsmoneymaker.core.AccentPalette
import com.smolkat.osrsmoneymaker.core.ThemeMode

data class Palette(
    val isLight: Boolean,
    val bg: Int,
    val surface: Int,
    val surfaceAlt: Int,
    val surfaceElevated: Int,
    val stroke: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentSoft: Int,
    val accentText: Int,
    val profit: Int,
    val profitSoft: Int,
    val warning: Int,
    val warningSoft: Int,
    val loss: Int,
    val lossSoft: Int,
    val f2p: Int,
    val f2pSoft: Int,
    val p2p: Int,
    val p2pSoft: Int,
    val navBg: Int,
    val ripple: Int
)

object UiTheme {
    fun resolve(context: Context, mode: ThemeMode, accentPalette: AccentPalette): Palette {
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val useLight = when (mode) {
            ThemeMode.LIGHT -> true
            ThemeMode.DARK, ThemeMode.AMOLED -> false
            ThemeMode.SYSTEM -> !systemDark
        }
        val isAmoled = mode == ThemeMode.AMOLED
        val accent = if (useLight) accentPalette.darkHex else accentPalette.hex
        val accentSoft = withAlpha(accent, if (useLight) 0x22 else 0x2A)
        val accentText = if (useLight) Color.WHITE else 0xFF12141A.toInt()

        return if (useLight) {
            Palette(
                isLight = true,
                bg = 0xFFF4F5F8.toInt(),
                surface = 0xFFFFFFFF.toInt(),
                surfaceAlt = 0xFFECEEF3.toInt(),
                surfaceElevated = 0xFFFFFFFF.toInt(),
                stroke = 0xFFE2E6EE.toInt(),
                textPrimary = 0xFF131722.toInt(),
                textSecondary = 0xFF4B5565.toInt(),
                textMuted = 0xFF7B8494.toInt(),
                accent = accent,
                accentSoft = accentSoft,
                accentText = accentText,
                profit = 0xFF047857.toInt(),
                profitSoft = 0x1E047857,
                warning = 0xFFB45309.toInt(),
                warningSoft = 0x1EB45309,
                loss = 0xFFB91C1C.toInt(),
                lossSoft = 0x1EB91C1C,
                f2p = 0xFF0369A1.toInt(),
                f2pSoft = 0x1A0369A1,
                p2p = 0xFF6D28D9.toInt(),
                p2pSoft = 0x1A6D28D9,
                navBg = 0xFFFFFFFF.toInt(),
                ripple = 0x18000000
            )
        } else {
            val bg = if (isAmoled) 0xFF000000.toInt() else 0xFF0E1016.toInt()
            val surface = if (isAmoled) 0xFF0C0E13.toInt() else 0xFF171A22.toInt()
            val surfaceAlt = if (isAmoled) 0xFF14171F.toInt() else 0xFF202430.toInt()
            val surfaceElevated = if (isAmoled) 0xFF181C26.toInt() else 0xFF262B38.toInt()
            val stroke = if (isAmoled) 0xFF222733.toInt() else 0xFF292E3D.toInt()
            val navBg = if (isAmoled) 0xFF050608.toInt() else 0xFF13161E.toInt()
            Palette(
                isLight = false,
                bg = bg,
                surface = surface,
                surfaceAlt = surfaceAlt,
                surfaceElevated = surfaceElevated,
                stroke = stroke,
                textPrimary = 0xFFF3F4F8.toInt(),
                textSecondary = 0xFFB4BAC8.toInt(),
                textMuted = 0xFF7B8294.toInt(),
                accent = accent,
                accentSoft = accentSoft,
                accentText = accentText,
                profit = 0xFF34D399.toInt(),
                profitSoft = 0x2434D399,
                warning = 0xFFFBBF24.toInt(),
                warningSoft = 0x24FBBF24,
                loss = 0xFFF87171.toInt(),
                lossSoft = 0x24F87171,
                f2p = 0xFF38BDF8.toInt(),
                f2pSoft = 0x2238BDF8,
                p2p = 0xFFA78BFA.toInt(),
                p2pSoft = 0x22A78BFA,
                navBg = navBg,
                ripple = 0x26FFFFFF
            )
        }
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
    }

    fun dp(context: Context, value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt()
    }

    fun roundedBg(
        context: Context,
        fill: Int,
        radiusDp: Float,
        strokeColor: Int = 0,
        strokeWidthDp: Float = 0f
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            if (strokeColor != 0 && strokeWidthDp > 0f) {
                setStroke(dp(context, strokeWidthDp).coerceAtLeast(1), strokeColor)
            }
        }
    }

    fun rippleBg(
        context: Context,
        fill: Int,
        rippleColor: Int,
        radiusDp: Float,
        strokeColor: Int = 0,
        strokeWidthDp: Float = 0f
    ): RippleDrawable {
        val content = roundedBg(context, fill, radiusDp, strokeColor, strokeWidthDp)
        val mask = roundedBg(context, Color.WHITE, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun circleBg(fill: Int, strokeColor: Int = 0, strokeWidthPx: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (strokeColor != 0 && strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
        }
    }

    fun label(
        context: Context,
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        tabular: Boolean = false,
        maxLines: Int = Int.MAX_VALUE
    ): TextView {
        return TextView(context).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            if (tabular) fontFeatureSettings = "tnum"
            this.maxLines = maxLines
            if (maxLines == 1) ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
        }
    }

    fun chip(
        context: Context,
        text: String,
        bgColor: Int,
        textColor: Int,
        borderColor: Int = 0,
        sizeSp: Float = 11f,
        padH: Float = 8f,
        padV: Float = 4f,
        radiusDp: Float = 999f,
        bold: Boolean = true
    ): TextView {
        return label(context, text, sizeSp, textColor, bold = bold, tabular = true, maxLines = 1).apply {
            background = roundedBg(context, bgColor, radiusDp, borderColor, if (borderColor != 0) 1f else 0f)
            setPadding(dp(context, padH), dp(context, padV), dp(context, padH), dp(context, padV))
            gravity = Gravity.CENTER
        }
    }

    fun filterPill(
        context: Context,
        p: Palette,
        text: String,
        selected: Boolean,
        onClick: () -> Unit
    ): TextView {
        val bg = if (selected) p.accentSoft else p.surfaceAlt
        val fg = if (selected) p.accent else p.textSecondary
        val stroke = if (selected) p.accent else p.stroke
        return label(context, text, 12f, fg, bold = selected, maxLines = 1).apply {
            background = rippleBg(context, bg, p.ripple, 999f, stroke, 1f)
            setPadding(dp(context, 12f), dp(context, 7f), dp(context, 12f), dp(context, 7f))
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }
    }

    fun primaryButton(
        context: Context,
        p: Palette,
        text: String,
        onClick: () -> Unit
    ): TextView {
        return label(context, text, 13.5f, p.accentText, bold = true, maxLines = 1).apply {
            background = rippleBg(context, p.accent, p.ripple, 12f)
            setPadding(dp(context, 16f), dp(context, 11f), dp(context, 16f), dp(context, 11f))
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }
    }

    fun secondaryButton(
        context: Context,
        p: Palette,
        text: String,
        onClick: () -> Unit
    ): TextView {
        return label(context, text, 13f, p.textPrimary, bold = true, maxLines = 1).apply {
            background = rippleBg(context, p.surfaceAlt, p.ripple, 12f, p.stroke, 1f)
            setPadding(dp(context, 14f), dp(context, 10f), dp(context, 14f), dp(context, 10f))
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }
    }

    fun iconButton(
        context: Context,
        p: Palette,
        resId: Int,
        tint: Int = p.textPrimary,
        sizeDp: Float = 38f,
        onClick: () -> Unit
    ): ImageView {
        return ImageView(context).apply {
            setImageResource(resId)
            setColorFilter(tint)
            val pad = dp(context, 9f)
            setPadding(pad, pad, pad, pad)
            val sz = dp(context, sizeDp)
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            background = RippleDrawable(
                ColorStateList.valueOf(p.ripple),
                null,
                circleBg(Color.WHITE)
            )
            setOnClickListener { onClick() }
        }
    }

    fun divider(context: Context, p: Palette, verticalMarginDp: Float = 0f): View {
        return View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 1f).coerceAtLeast(1)
            ).apply {
                if (verticalMarginDp > 0f) {
                    val m = dp(context, verticalMarginDp)
                    topMargin = m
                    bottomMargin = m
                }
            }
            setBackgroundColor(p.stroke)
        }
    }

    fun vSpace(context: Context, heightDp: Float): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, heightDp))
    }

    fun hSpace(context: Context, widthDp: Float): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, widthDp), 1)
    }

    fun card(
        context: Context,
        p: Palette,
        radiusDp: Float = 16f,
        padDp: Float = 14f,
        fill: Int = p.surface,
        borderColor: Int = p.stroke
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(context, fill, radiusDp, borderColor, 1f)
            val pad = dp(context, padDp)
            setPadding(pad, pad, pad, pad)
        }
    }

    fun iconPillButton(
        context: Context,
        p: Palette,
        iconRes: Int,
        text: String,
        textColor: Int,
        bgColor: Int,
        borderColor: Int = 0,
        sizeSp: Float = 12f,
        padHDp: Float = 11f,
        padVDp: Float = 7f,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rippleBg(context, bgColor, p.ripple, 999f, borderColor, if (borderColor != 0) 1f else 0f)
            setPadding(dp(context, padHDp), dp(context, padVDp), dp(context, padHDp), dp(context, padVDp))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(textColor)
                val sz = dp(context, 13.5f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                    rightMargin = dp(context, 4f)
                }
            }
            addView(iv)
            addView(label(context, text, sizeSp, textColor, bold = true, maxLines = 1))
        }
    }

    fun sectionHeader(
        context: Context,
        p: Palette,
        iconRes: Int,
        text: String,
        tint: Int = p.accent
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(tint)
                val sz = dp(context, 14f)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                    rightMargin = dp(context, 6f)
                }
            }
            addView(iv)
            addView(label(context, text, 11f, p.textMuted, bold = true, maxLines = 1))
        }
    }

    fun iconBadge(
        context: Context,
        iconRes: Int,
        fgColor: Int,
        bgColor: Int,
        boxDp: Float = 32f,
        iconDp: Float = 17f,
        radiusDp: Float = 10f
    ): android.widget.FrameLayout {
        return android.widget.FrameLayout(context).apply {
            val b = dp(context, boxDp)
            layoutParams = LinearLayout.LayoutParams(b, b)
            background = roundedBg(context, bgColor, radiusDp)
            val iv = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(fgColor)
                val sz = dp(context, iconDp)
                layoutParams = android.widget.FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
            }
            addView(iv)
        }
    }

    fun categoryIconRes(cat: com.smolkat.osrsmoneymaker.core.MethodCategory): Int {
        return when (cat) {
            com.smolkat.osrsmoneymaker.core.MethodCategory.COMBAT -> com.smolkat.osrsmoneymaker.R.drawable.ic_cat_combat
            com.smolkat.osrsmoneymaker.core.MethodCategory.SKILLING -> com.smolkat.osrsmoneymaker.R.drawable.ic_cat_skilling
            com.smolkat.osrsmoneymaker.core.MethodCategory.PROCESSING -> com.smolkat.osrsmoneymaker.R.drawable.ic_cat_processing
            com.smolkat.osrsmoneymaker.core.MethodCategory.COLLECTING -> com.smolkat.osrsmoneymaker.R.drawable.ic_cat_collecting
            com.smolkat.osrsmoneymaker.core.MethodCategory.RECURRING -> com.smolkat.osrsmoneymaker.R.drawable.ic_recurring
            else -> com.smolkat.osrsmoneymaker.R.drawable.ic_cat_misc
        }
    }

    fun categoryColor(cat: com.smolkat.osrsmoneymaker.core.MethodCategory, p: Palette): Int {
        return when (cat) {
            com.smolkat.osrsmoneymaker.core.MethodCategory.COMBAT -> p.loss
            com.smolkat.osrsmoneymaker.core.MethodCategory.SKILLING -> p.profit
            com.smolkat.osrsmoneymaker.core.MethodCategory.PROCESSING -> p.warning
            com.smolkat.osrsmoneymaker.core.MethodCategory.COLLECTING -> p.f2p
            com.smolkat.osrsmoneymaker.core.MethodCategory.RECURRING -> p.p2p
            else -> p.accent
        }
    }
}
