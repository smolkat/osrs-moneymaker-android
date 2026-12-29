package com.smolkat.osrsmoneymaker.ui

import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.smolkat.osrsmoneymaker.core.Formatters
import com.smolkat.osrsmoneymaker.core.OsrsMath
import com.smolkat.osrsmoneymaker.core.RoutineEval
import com.smolkat.osrsmoneymaker.data.AppController
import java.util.Locale

object BonderDialogs {
    fun showGpInput(
        context: Context,
        palette: Palette,
        title: String,
        hintText: String,
        initial: String,
        onSave: (Long) -> Unit
    ) {
        val input = EditText(context).apply {
            hint = hintText
            setText(initial)
            setSingleLine(true)
            setPadding(
                UiTheme.dp(context, 16f), UiTheme.dp(context, 12f),
                UiTheme.dp(context, 16f), UiTheme.dp(context, 12f)
            )
        }
        val dlgTheme = if (palette.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert
        AlertDialog.Builder(context, dlgTheme)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val parsed = OsrsMath.parseGp(input.text.toString())
                if (parsed == null) {
                    Toast.makeText(context, "Enter GP like 500k, 2.5m, or 10500000", Toast.LENGTH_SHORT).show()
                } else {
                    onSave(parsed)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showTimePicker(
        context: Context,
        title: String,
        initialMinuteOfDay: Int,
        onSave: (Int) -> Unit
    ) {
        val h = ((initialMinuteOfDay / 60) % 24 + 24) % 24
        val m = ((initialMinuteOfDay % 60) + 60) % 60
        TimePickerDialog(context, { _, hourOfDay, minute ->
            onSave(hourOfDay * 60 + minute)
        }, h, m, true).apply {
            setTitle(title)
            show()
        }
    }

    fun showRateEditor(
        context: Context,
        controller: AppController,
        palette: Palette,
        ev: RoutineEval
    ) {
        val hasRealRate = ev.def.baseRate > 1.0 && ev.def.rateUnit.isNotEmpty()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiTheme.dp(context, 18f)
            setPadding(pad, UiTheme.dp(context, 10f), pad, UiTheme.dp(context, 6f))
        }

        val infoText = if (hasRealRate) {
            String.format(Locale.US, "Wiki baseline: %.0f %s (1.00×)", ev.def.baseRate, ev.def.rateUnit)
        } else {
            "Wiki baseline: 1.00× yield / profit"
        }
        container.addView(UiTheme.label(context, infoText, 12.5f, palette.textSecondary))
        container.addView(UiTheme.vSpace(context, 8f))

        val rateInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(
                if (hasRealRate) String.format(Locale.US, "%.0f", ev.effectiveRate)
                else String.format(Locale.US, "%.2f", ev.rateMultiplier)
            )
            hint = if (hasRealRate) "Your ${ev.def.rateUnit}" else "Multiplier (e.g. 0.85)"
        }
        val rateLabel = if (hasRealRate) "Your rate (${ev.def.rateUnit})" else "Your rate multiplier (×)"
        container.addView(UiTheme.label(context, rateLabel, 12f, palette.textPrimary, bold = true))
        container.addView(rateInput)

        val quickRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(-0.2 to "-20%", -0.1 to "-10%", 0.0 to "Reset", 0.1 to "+10%", 0.2 to "+20%").forEachIndexed { idx, (delta, lbl) ->
            if (idx > 0) quickRow.addView(UiTheme.hSpace(context, 4f))
            quickRow.addView(
                UiTheme.filterPill(context, palette, lbl, false) {
                    val curMult = if (hasRealRate) {
                        val v = rateInput.text.toString().toDoubleOrNull() ?: ev.effectiveRate
                        (v / ev.def.baseRate).coerceIn(0.1, 5.0)
                    } else {
                        (rateInput.text.toString().toDoubleOrNull() ?: ev.rateMultiplier).coerceIn(0.1, 5.0)
                    }
                    val nextMult = if (delta == 0.0) 1.0 else (curMult + delta).coerceIn(0.1, 5.0)
                    rateInput.setText(
                        if (hasRealRate) String.format(Locale.US, "%.0f", ev.def.baseRate * nextMult)
                        else String.format(Locale.US, "%.2f", nextMult)
                    )
                }.apply {
                    setPadding(UiTheme.dp(context, 4f), UiTheme.dp(context, 6f), UiTheme.dp(context, 4f), UiTheme.dp(context, 6f))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
        }
        container.addView(UiTheme.vSpace(context, 6f))
        container.addView(quickRow)
        container.addView(UiTheme.vSpace(context, 10f))

        val durInput = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(String.format(Locale.US, "%.1f", ev.effectiveActiveMinutes))
            hint = "Minutes (e.g. 15 or 60)"
        }
        container.addView(UiTheme.label(context, "Session / Run duration (minutes)", 12f, palette.textPrimary, bold = true))
        container.addView(durInput)
        container.addView(UiTheme.vSpace(context, 6f))
        container.addView(
            UiTheme.label(
                context,
                "Default: ${Formatters.formatDurationMinutes(ev.def.activeMinutes)} · Changing duration updates GP/min & Bond micro-session size.",
                11f,
                palette.textMuted
            )
        )

        val dlgTheme = if (palette.isLight) android.R.style.Theme_Material_Light_Dialog_Alert
        else android.R.style.Theme_Material_Dialog_Alert
        AlertDialog.Builder(context, dlgTheme)
            .setTitle("Customize: ${ev.def.shortTitle}")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val rawRate = rateInput.text.toString().toDoubleOrNull()
                val rawDur = durInput.text.toString().toDoubleOrNull()
                val mult = when {
                    rawRate == null || rawRate <= 0.0 -> null
                    hasRealRate -> (rawRate / ev.def.baseRate).coerceIn(0.1, 5.0)
                    else -> rawRate.coerceIn(0.1, 5.0)
                }
                val dur = when {
                    rawDur == null || rawDur <= 0.0 -> null
                    kotlin.math.abs(rawDur - ev.def.activeMinutes) < 0.05 -> null
                    else -> rawDur.coerceIn(0.25, 120.0)
                }
                controller.setMethodOverrides(ev.def.id, mult, dur)
            }
            .setNeutralButton("Reset Wiki") { _, _ ->
                controller.resetMethodOverrides(ev.def.id)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
