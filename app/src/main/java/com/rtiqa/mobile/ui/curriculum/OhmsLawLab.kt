package com.rtiqa.mobile.ui.curriculum

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun OhmsLawLab(trial: OhmsLawTrial, isArabic: Boolean, description: String, onRecord: (Int) -> Unit) {
    var setting by rememberSaveable { mutableIntStateOf(trial.initial) }
    val baseline = trial.measure(trial.initial)
    val reading = trial.measure(setting)
    val changesVoltage = trial == OhmsLawTrial.VOLTAGE
    val targetReached = setting == trial.target
    val prompt = if (changesVoltage) {
        if (isArabic) "ارفع الجهد من ٤ إلى ٨ فولت. ستبقى المقاومة عند ٤ أوم."
        else "Raise the voltage from 4 to 8 volts. Resistance stays at 4 ohms."
    } else {
        if (isArabic) "ارفع المقاومة من ٤ إلى ٨ أوم. سيبقى الجهد عند ٨ فولت."
        else "Raise the resistance from 4 to 8 ohms. Voltage stays at 8 volts."
    }
    val increase = if (changesVoltage) {
        if (isArabic) "زيادة الجهد" else "Increase voltage"
    } else {
        if (isArabic) "زيادة المقاومة" else "Increase resistance"
    }
    val decrease = if (changesVoltage) {
        if (isArabic) "خفض الجهد" else "Decrease voltage"
    } else {
        if (isArabic) "خفض المقاومة" else "Decrease resistance"
    }

    LabHeading(
        if (changesVoltage) {
            if (isArabic) "غيّر الجهد" else "Change the voltage"
        } else {
            if (isArabic) "غيّر المقاومة" else "Change the resistance"
        }
    )
    Text(prompt, style = MaterialTheme.typography.bodyLarge)

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircuitDiagram(
                description = description
            )
            Text(
                if (isArabic) "التيار الآن ${currentText(reading, isArabic)}" else "Current now ${currentText(reading, isArabic)}",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag("ohms_law_current").semantics { liveRegion = LiveRegionMode.Polite }
            )
            Text(
                if (isArabic) "قبل التغيير ${currentText(baseline, isArabic)}" else "Before the change ${currentText(baseline, isArabic)}",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }

    val value = pilotNumber(setting, isArabic)
    val controlLabel = if (changesVoltage) {
        if (isArabic) "الجهد · $value فولت" else "Voltage · $value volts"
    } else {
        if (isArabic) "المقاومة · $value أوم" else "Resistance · $value ohms"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(controlLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        LabAdjustButton("−", decrease, setting - trial.allowedValues.step in trial.allowedValues) {
            setting -= trial.allowedValues.step
        }
        LabAdjustButton("+", increase, setting + trial.allowedValues.step in trial.allowedValues) {
            setting += trial.allowedValues.step
        }
    }
    if (targetReached) {
        Text(
            if (isArabic) "بلغت القيمة المطلوبة. قارن بين التيار الآن والتيار قبل التغيير."
            else "You reached the target. Compare the current now with the reading before the change.",
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge
        )
    }
    LabButton(
        if (isArabic) "سجّل المقارنة وتابع" else "Record the comparison",
        enabled = targetReached,
        onClick = { if (targetReached) onRecord(setting) }
    )
}

@Composable
private fun LabAdjustButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
    ) {
        Text(
            text = symbol,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { contentDescription = description }
        )
    }
}

@Composable
private fun CircuitDiagram(description: String) {
    val wire = MaterialTheme.colorScheme.onPrimaryContainer
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .semantics { contentDescription = description }
    ) {
        val left = size.width * 0.16f
        val right = size.width * 0.84f
        val top = size.height * 0.22f
        val bottom = size.height * 0.84f
        val middle = (left + right) / 2f
        val resistorHalf = (right - left) * 0.22f
        val resistorStart = middle - resistorHalf
        val resistorEnd = middle + resistorHalf
        val batteryHalfGap = 5.dp.toPx()
        val stroke = 2.dp.toPx()
        val path = Path().apply {
            moveTo(resistorStart, top)
            lineTo(left, top)
            lineTo(left, bottom)
            lineTo(middle - batteryHalfGap, bottom)
            moveTo(middle + batteryHalfGap, bottom)
            lineTo(right, bottom)
            lineTo(right, top)
            lineTo(resistorEnd, top)
            for (point in 1..7) {
                val x = resistorEnd - point * (resistorEnd - resistorStart) / 8f
                val direction = if (point % 2 == 0) -1 else 1
                lineTo(x, top + direction * 8.dp.toPx())
            }
            lineTo(resistorStart, top)
        }
        drawPath(path, wire, style = Stroke(width = stroke, cap = StrokeCap.Round))
        drawLine(
            wire,
            Offset(middle - batteryHalfGap, bottom - 12.dp.toPx()),
            Offset(middle - batteryHalfGap, bottom + 12.dp.toPx()),
            stroke,
            StrokeCap.Round
        )
        drawLine(
            wire,
            Offset(middle + batteryHalfGap, bottom - 7.dp.toPx()),
            Offset(middle + batteryHalfGap, bottom + 7.dp.toPx()),
            stroke,
            StrokeCap.Round
        )
    }
}

private fun currentText(reading: CircuitReading, isArabic: Boolean): String {
    val current = pilotNumber(reading.current, isArabic)
    return if (isArabic) "$current أمبير" else if (reading.current == 1.0) "$current amp" else "$current amps"
}

internal fun pilotNumber(value: Number, isArabic: Boolean): String =
    NumberFormat.getNumberInstance(if (isArabic) Locale.forLanguageTag("ar") else Locale.ENGLISH)
        .apply { maximumFractionDigits = 2 }
        .format(value)

internal data class CircuitReading(val voltage: Int, val resistance: Int) {
    val current: Double get() = voltage.toDouble() / resistance
}

internal enum class OhmsLawTrial(val minimum: Int, val initial: Int, val target: Int) {
    VOLTAGE(0, 4, 8),
    RESISTANCE(2, 4, 8);

    val allowedValues = minimum..12 step 2

    fun measure(value: Int): CircuitReading = when (this) {
        VOLTAGE -> CircuitReading(voltage = value, resistance = 4)
        RESISTANCE -> CircuitReading(voltage = 8, resistance = value)
    }
}

@Composable
private fun LabHeading(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun LabButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ohms_law_continue")) { Text(label) }
}
