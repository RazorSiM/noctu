package wtf.raz.noctu.ui.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.prefs.BundledFont
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.TextAlignment
import wtf.raz.noctu.ui.components.NoctuFilterChip
import wtf.raz.noctu.ui.components.SliderControl
import wtf.raz.noctu.ui.components.ToggleRow
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.LiterataFamily
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.ReadingTheme
import wtf.raz.noctu.ui.theme.colorsForTheme
import kotlin.math.roundToInt

/** Live-preview Layout bottom sheet. */
@Composable
fun LayoutBottomSheet(
    prefs: LayoutPreferences,
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val scope = rememberCoroutineScope()
    var customFonts by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    LaunchedEffect(container) {
        customFonts = withContext(Dispatchers.IO) { container.bookStorage.listCustomFonts() }
    }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val file = withContext(Dispatchers.IO) { container.bookStorage.importCustomFont(uri) }
                    container.layoutPreferences.update {
                        it.copy(font = BundledFont.CUSTOM, customFontPath = file.absolutePath)
                    }
                    customFonts = withContext(Dispatchers.IO) { container.bookStorage.listCustomFonts() }
                }
            }
        }
    }

    val sheetShape = RoundedCornerShape(topStart = NoctuDimens.radiusLg, topEnd = NoctuDimens.radiusLg)
    Column(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .padding(top = 48.dp)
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
            Text(text = "Layout", style = typography.sheetTitle, color = colors.inkStrong)
            Text(
                text = "Reset defaults",
                style = typography.uiSmall,
                color = colors.inkMuted,
                modifier = Modifier.clickable {
                    scope.launch { container.layoutPreferences.resetDefaults() }
                },
            )
        }
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 5 theme swatches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReadingTheme.entries.forEach { theme ->
                    val swatchColors = colorsForTheme(theme)
                    val selected = prefs.theme == theme
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                scope.launch { container.layoutPreferences.update { it.copy(theme = theme) } }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                                .background(swatchColors.ground)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) colors.accent else colors.border,
                                    shape = RoundedCornerShape(NoctuDimens.radiusSm),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Aa",
                                fontFamily = LiterataFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = swatchColors.ink,
                            )
                        }
                        Text(
                            text = theme.label,
                            style = typography.uiMeta,
                            color = if (selected) colors.accent else colors.inkMuted,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Font family selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(BundledFont.LITERATA, BundledFont.SOURCE_SERIF, BundledFont.DM_SANS).forEach { font ->
                    NoctuFilterChip(
                        label = font.displayName,
                        active = prefs.font == font,
                        onClick = {
                            scope.launch { container.layoutPreferences.update { it.copy(font = font) } }
                        },
                    )
                }
                customFonts.forEach { fontFile ->
                    NoctuFilterChip(
                        label = fontFile.nameWithoutExtension.take(14),
                        active = prefs.font == BundledFont.CUSTOM && prefs.customFontPath == fontFile.absolutePath,
                        onClick = {
                            scope.launch {
                                container.layoutPreferences.update {
                                    it.copy(font = BundledFont.CUSTOM, customFontPath = fontFile.absolutePath)
                                }
                            }
                        },
                    )
                }
                NoctuFilterChip(
                    label = "+ Font",
                    active = false,
                    onClick = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) },
                )
            }

            SliderControl(
                label = "Font size",
                formattedValue = "${prefs.fontSizeSp.roundToInt()} pt",
                value = prefs.fontSizeSp,
                valueRange = 13f..28f,
                step = 1f,
                onValueChange = { v ->
                    scope.launch { container.layoutPreferences.update { it.copy(fontSizeSp = v.roundToInt().toFloat()) } }
                },
            )

            SliderControl(
                label = "Font weight",
                formattedValue = "${prefs.fontWeight}",
                value = prefs.fontWeight.toFloat(),
                valueRange = 300f..700f,
                step = 50f,
                onValueChange = { v ->
                    val snapped = ((v / 50f).roundToInt() * 50).coerceIn(300, 700)
                    scope.launch { container.layoutPreferences.update { it.copy(fontWeight = snapped) } }
                },
            )

            SliderControl(
                label = "Line spacing",
                formattedValue = "%.2f×".format(prefs.lineSpacing),
                value = prefs.lineSpacing,
                valueRange = 1.2f..2.2f,
                step = 0.05f,
                onValueChange = { v ->
                    val snapped = (v * 20f).roundToInt() / 20f
                    scope.launch { container.layoutPreferences.update { it.copy(lineSpacing = snapped) } }
                },
            )

            SliderControl(
                label = "Margins",
                formattedValue = "${prefs.horizontalMarginDp} dp",
                value = prefs.horizontalMarginDp.toFloat(),
                valueRange = 12f..48f,
                step = 2f,
                onValueChange = { v ->
                    val snapped = ((v / 2f).roundToInt() * 2).coerceIn(12, 48)
                    scope.launch { container.layoutPreferences.update { it.copy(horizontalMarginDp = snapped) } }
                },
            )

            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "Alignment", style = typography.uiBase, color = colors.inkStrong)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                        .background(colors.surfaceRaised)
                        .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                        .padding(2.dp),
                ) {
                    AlignmentSegItem(
                        label = "Justified",
                        active = prefs.alignment == TextAlignment.JUSTIFIED,
                        onClick = {
                            scope.launch { container.layoutPreferences.update { it.copy(alignment = TextAlignment.JUSTIFIED) } }
                        },
                    )
                    AlignmentSegItem(
                        label = "Left",
                        active = prefs.alignment == TextAlignment.LEFT,
                        onClick = {
                            scope.launch { container.layoutPreferences.update { it.copy(alignment = TextAlignment.LEFT) } }
                        },
                    )
                }
            }

            ToggleRow(
                title = "Publisher indents",
                subtitle = "Keep book paragraph spacing",
                checked = prefs.publisherIndents,
                onCheckedChange = { checked ->
                    scope.launch { container.layoutPreferences.update { it.copy(publisherIndents = checked) } }
                },
                showDivider = false,
            )
        }
    }
}

@Composable
private fun AlignmentSegItem(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = NoctuTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) colors.accentDim else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = NoctuTheme.typography.uiMeta.copy(
                fontSize = 12.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            ),
            color = if (active) colors.accent else colors.inkMuted,
        )
    }
}
