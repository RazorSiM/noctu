package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Layout stepper slider with tabular value readout and gilt track. */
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

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = typography.uiSmall,
                color = colors.inkMuted,
            )
            Text(
                text = formattedValue,
                style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.inkStrong,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                    .height(28.dp),
                colors = SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = colors.surfaceRaised,
                ),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .border(2.dp, colors.surface, CircleShape),
                    )
                },
                track = { sliderState ->
                    SliderDefaults.Track(
                        sliderState = sliderState,
                        modifier = Modifier.height(3.dp),
                        thumbTrackGapSize = 0.dp,
                        drawStopIndicator = {},
                        colors = SliderDefaults.colors(
                            activeTrackColor = colors.accent,
                            inactiveTrackColor = colors.surfaceRaised,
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
        }
    }
}

@Composable
private fun StepButton(
    onClick: () -> Unit,
    isIncrement: Boolean,
) {
    val colors = NoctuTheme.colors
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.border, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isIncrement) NoctuIcons.Plus else NoctuIcons.Minus,
            contentDescription = if (isIncrement) "Increase" else "Decrease",
            tint = colors.ink,
            modifier = Modifier.size(12.dp),
        )
    }
}
