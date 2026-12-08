package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Compact single-row monochrome stepper slider with borderless +/- glyphs and tabular value. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SliderControl(
    label: String,
    formattedValue: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = typography.uiSmall,
            color = colors.inkMuted,
            modifier = Modifier.width(66.dp),
            maxLines = 1,
        )

        StepButton(
            onClick = { onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive)) },
            isIncrement = false,
        )

        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .weight(1f)
                .height(24.dp),
            colors = SliderDefaults.colors(
                thumbColor = colors.inkStrong,
                activeTrackColor = colors.ink,
                inactiveTrackColor = colors.border,
            ),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(colors.inkStrong),
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(2.dp),
                    thumbTrackGapSize = 0.dp,
                    drawStopIndicator = {},
                    colors = SliderDefaults.colors(
                        activeTrackColor = colors.ink,
                        inactiveTrackColor = colors.border,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent,
                    ),
                )
            },
        )

        StepButton(
            onClick = { onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive)) },
            isIncrement = true,
        )

        Text(
            text = formattedValue,
            style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.inkStrong,
            textAlign = TextAlign.End,
            modifier = Modifier.width(50.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun StepButton(
    onClick: () -> Unit,
    isIncrement: Boolean,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isIncrement) NoctuIcons.Plus else NoctuIcons.Minus,
            contentDescription = if (isIncrement) "Increase" else "Decrease",
            tint = NoctuTheme.colors.inkMuted,
            modifier = Modifier.size(14.dp),
        )
    }
}
