package wtf.raz.noctu.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.resolvedTheme
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.ToggleRow
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import kotlin.math.roundToInt

/** Compact Brightness & Extra-Dim bottom sheet with safe Night/Day theme switch. */
@Composable
fun BrightnessBottomSheet(
    prefs: LayoutPreferences,
    container: AppContainer,
    brightnessLevel: Float,
    matchSystemBrightness: Boolean,
    onBrightnessChange: (Float) -> Unit,
    onMatchSystemChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val scope = rememberCoroutineScope()
    val effectiveTheme = prefs.resolvedTheme(isSystemInDarkTheme())
    val clamped = brightnessLevel.coerceIn(0.01f, 1f)
    val isExtraDim = !matchSystemBrightness && clamped <= 0.35f
    val pct = (clamped * 100f).roundToInt()

    val sheetShape = RoundedCornerShape(topStart = NoctuDimens.radiusLg, topEnd = NoctuDimens.radiusLg)
    Column(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .clip(sheetShape)
            .background(colors.surface)
            .border(1.dp, colors.border, sheetShape)
            .consumeClicks()
            .padding(horizontal = NoctuDimens.space5, vertical = 10.dp)
            .navigationBarsPadding(),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                .background(colors.border),
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "Brightness", style = typography.sheetTitle, color = colors.inkStrong)

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                    .background(colors.ground)
                    .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                    .padding(2.dp),
            ) {
                NightDaySegItem(
                    label = "Night",
                    icon = NoctuIcons.Moon,
                    active = effectiveTheme.isDark,
                    onClick = {
                        if (!effectiveTheme.isDark || prefs.autoTheme) {
                            scope.launch {
                                container.layoutPreferences.update {
                                    it.copy(autoTheme = false, theme = it.lastDarkTheme)
                                }
                            }
                        }
                    },
                )
                NightDaySegItem(
                    label = "Day",
                    icon = NoctuIcons.Sun,
                    active = !effectiveTheme.isDark,
                    onClick = {
                        if (effectiveTheme.isDark || prefs.autoTheme) {
                            scope.launch {
                                container.layoutPreferences.update {
                                    it.copy(autoTheme = false, theme = it.lastLightTheme)
                                }
                            }
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = if (isExtraDim) NoctuIcons.Moon else NoctuIcons.Sun,
                    contentDescription = null,
                    tint = if (isExtraDim) colors.accent else colors.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = when {
                        matchSystemBrightness -> "System"
                        isExtraDim -> "Extra-Dim"
                        else -> "Screen"
                    },
                    style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                    color = if (isExtraDim) colors.accent else colors.inkMuted,
                )
            }
            Text(
                text = if (matchSystemBrightness) "Auto" else "$pct%",
                style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.inkStrong,
            )
        }
        Spacer(Modifier.height(8.dp))

        val barShape = RoundedCornerShape(NoctuDimens.radiusSm)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .testTag("brightness_bar")
                .clip(barShape)
                .background(colors.ground)
                .border(1.dp, colors.border, barShape)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val width = size.width.coerceAtLeast(1)
                        onBrightnessChange((offset.x / width).coerceIn(0.01f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val width = size.width.coerceAtLeast(1)
                        onBrightnessChange((change.position.x / width).coerceIn(0.01f, 1f))
                    }
                },
        ) {
            val fillFraction = if (matchSystemBrightness) 0.5f else clamped
            val fillColor = if (isExtraDim) colors.accentDim else colors.surfaceRaised
            val edgeColor = if (isExtraDim) colors.accent else colors.inkStrong

            Box(
                modifier = Modifier
                    .fillMaxWidth(fillFraction)
                    .fillMaxHeight()
                    .background(fillColor),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(edgeColor),
                )
            }

            // 35% threshold tick separating OLED Extra-Dim from normal screen brightness
            Box(
                modifier = Modifier
                    .offset(x = maxWidth * 0.35f)
                    .padding(vertical = 5.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(colors.border),
            )
        }
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "OLED Extra-Dim",
                style = typography.uiMeta,
                color = colors.inkStatus,
            )
            Text(
                text = "Screen brightness",
                style = typography.uiMeta,
                color = colors.inkStatus,
            )
        }
        Spacer(Modifier.height(10.dp))

        ToggleRow(
            title = "Match system brightness",
            subtitle = "Follow device auto-brightness above Extra-Dim",
            checked = matchSystemBrightness,
            onCheckedChange = onMatchSystemChange,
            showDivider = true,
        )
        ToggleRow(
            title = "Auto theme",
            subtitle = "Follow system dark mode",
            checked = prefs.autoTheme,
            onCheckedChange = { checked ->
                scope.launch {
                    container.layoutPreferences.update { it.copy(autoTheme = checked) }
                }
            },
            showDivider = true,
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tip: slide up or down along the left edge anytime while reading.",
            style = typography.uiMeta.copy(fontSize = 12.sp),
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun NightDaySegItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = NoctuTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) colors.surfaceRaised else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) colors.inkStrong else colors.inkMuted,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            style = NoctuTheme.typography.uiMeta.copy(
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (active) colors.inkStrong else colors.inkMuted,
        )
    }
}
