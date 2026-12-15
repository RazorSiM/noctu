package wtf.raz.noctu.ui.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.core.prefs.BundledFont
import wtf.raz.noctu.core.prefs.HyphenationMode
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.core.prefs.TextAlignment
import wtf.raz.noctu.core.prefs.resolvedTheme
import wtf.raz.noctu.renderer.TypefaceResolver
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.SliderControl
import wtf.raz.noctu.ui.components.ToggleRow
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.LiterataFamily
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.ReadingTheme
import wtf.raz.noctu.ui.theme.colorsForTheme
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DEFAULT_TYPEFACE_SAMPLE = "Call me Ishmael. Some years ago—never mind how long precisely"

/** Compact live-preview Layout sheet with Option A in-sheet Typeface specimen picker. */
@Composable
fun LayoutBottomSheet(
    prefs: LayoutPreferences,
    container: AppContainer,
    modifier: Modifier = Modifier,
    sampleExcerpt: String = DEFAULT_TYPEFACE_SAMPLE,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val scope = rememberCoroutineScope()
    var showingTypefaces by remember { mutableStateOf(false) }
    var customFonts by remember { mutableStateOf<List<File>>(emptyList()) }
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

    val activeFontName = if (prefs.font == BundledFont.CUSTOM && !prefs.customFontPath.isNullOrBlank()) {
        File(prefs.customFontPath).nameWithoutExtension.take(18)
    } else {
        prefs.font.displayName
    }
    val activeFontFamily = remember(prefs.font, prefs.customFontPath) {
        TypefaceResolver.resolveComposeFontFamily(prefs.font, prefs.customFontPath)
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

        if (showingTypefaces) {
            TypefacePickerContent(
                prefs = prefs,
                customFonts = customFonts,
                sampleExcerpt = sampleExcerpt.ifBlank { DEFAULT_TYPEFACE_SAMPLE },
                onBack = { showingTypefaces = false },
                onImport = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) },
                onSelectBundled = { font ->
                    scope.launch { container.layoutPreferences.update { it.copy(font = font) } }
                },
                onSelectCustom = { file ->
                    scope.launch {
                        container.layoutPreferences.update {
                            it.copy(font = BundledFont.CUSTOM, customFontPath = file.absolutePath)
                        }
                    }
                },
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "Layout", style = typography.sheetTitle, color = colors.inkStrong)
                Text(
                    text = "Reset",
                    style = typography.uiSmall,
                    color = colors.inkMuted,
                    modifier = Modifier.clickable {
                        scope.launch { container.layoutPreferences.resetDefaults() }
                    },
                )
            }
            Spacer(Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 5 theme swatches
                val activeTheme = prefs.resolvedTheme(isSystemInDarkTheme())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReadingTheme.entries.forEach { theme ->
                        val swatchColors = colorsForTheme(theme)
                        val selected = activeTheme == theme
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    scope.launch {
                                        container.layoutPreferences.update {
                                            it.copy(autoTheme = false, theme = theme)
                                        }
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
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
                                style = typography.uiMeta.copy(
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                ),
                                color = if (selected) colors.inkStrong else colors.inkMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Option A Typeface row
                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clickable { showingTypefaces = true },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Typeface",
                        style = typography.uiSmall,
                        color = colors.inkMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = activeFontName,
                            fontFamily = activeFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkStrong,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = NoctuIcons.ChevronRight,
                            contentDescription = "Choose typeface",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

                SliderControl(
                    label = "Size",
                    formattedValue = "${prefs.fontSizeSp.roundToInt()} pt",
                    value = prefs.fontSizeSp,
                    valueRange = 13f..28f,
                    step = 1f,
                    onValueChange = { v ->
                        scope.launch { container.layoutPreferences.update { it.copy(fontSizeSp = v.roundToInt().toFloat()) } }
                    },
                )

                SliderControl(
                    label = "Weight",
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
                    label = "Spacing",
                    formattedValue = if (abs(prefs.lineSpacing - 1f) < 0.005f) "1×" else "%.2f×".format(prefs.lineSpacing),
                    value = prefs.lineSpacing,
                    valueRange = 1.00f..1.85f,
                    step = 0.05f,
                    onValueChange = { v ->
                        val snapped = ((v * 20f).roundToInt() / 20f).coerceIn(1.00f, 1.85f)
                        scope.launch { container.layoutPreferences.update { it.copy(lineSpacing = snapped) } }
                    },
                )

                SliderControl(
                    label = "Margins",
                    formattedValue = "${prefs.horizontalMarginDp} dp",
                    value = prefs.horizontalMarginDp.toFloat(),
                    valueRange = 12f..40f,
                    step = 2f,
                    onValueChange = { v ->
                        val snapped = ((v / 2f).roundToInt() * 2).coerceIn(12, 40)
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
                            .background(colors.ground)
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "Hyphenation", style = typography.uiBase, color = colors.inkStrong)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                            .background(colors.ground)
                            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                            .padding(2.dp),
                    ) {
                        HyphenationMode.entries.forEach { mode ->
                            AlignmentSegItem(
                                label = mode.label,
                                active = prefs.hyphenation == mode,
                                onClick = {
                                    scope.launch { container.layoutPreferences.update { it.copy(hyphenation = mode) } }
                                },
                            )
                        }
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
}

@Composable
private fun TypefacePickerContent(
    prefs: LayoutPreferences,
    customFonts: List<File>,
    sampleExcerpt: String,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onSelectBundled: (BundledFont) -> Unit,
    onSelectCustom: (File) -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NoctuIcons.ArrowBack,
                    contentDescription = "Back to Layout",
                    tint = colors.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(text = "Typeface", style = typography.sheetTitle, color = colors.inkStrong)
        }

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                .clickable(onClick = onImport)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = NoctuIcons.Plus,
                contentDescription = null,
                tint = colors.inkStrong,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "Import",
                style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                color = colors.inkStrong,
            )
        }
    }
    Spacer(Modifier.height(10.dp))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        listOf(BundledFont.LITERATA, BundledFont.SOURCE_SERIF, BundledFont.DM_SANS).forEachIndexed { idx, font ->
            val family = remember(font) { TypefaceResolver.resolveComposeFontFamily(font, null) }
            val hasMore = customFonts.isNotEmpty() || idx < 2
            TypefaceSpecimenRow(
                name = font.displayName,
                tag = font.category,
                sample = sampleExcerpt,
                fontFamily = family,
                selected = prefs.font == font,
                showDivider = hasMore,
                onClick = { onSelectBundled(font) },
            )
        }

        if (customFonts.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Imported",
                style = typography.uiMeta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(2.dp))
            customFonts.forEachIndexed { idx, file ->
                val family = remember(file.absolutePath) { TypefaceResolver.resolveCustomFontFamily(file) }
                TypefaceSpecimenRow(
                    name = file.nameWithoutExtension,
                    tag = "Custom",
                    sample = sampleExcerpt,
                    fontFamily = family,
                    selected = prefs.font == BundledFont.CUSTOM && prefs.customFontPath == file.absolutePath,
                    showDivider = idx < customFonts.lastIndex,
                    onClick = { onSelectCustom(file) },
                )
            }
        }
    }
}

@Composable
private fun TypefaceSpecimenRow(
    name: String,
    tag: String,
    sample: String,
    fontFamily: FontFamily,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = NoctuTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = name,
                        fontFamily = fontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.inkStrong,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = tag,
                        style = NoctuTheme.typography.uiMeta,
                        color = colors.inkMuted,
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = NoctuIcons.Check,
                        contentDescription = "Selected",
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = sample,
                fontFamily = fontFamily,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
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
            .background(if (active) colors.surfaceRaised else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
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
