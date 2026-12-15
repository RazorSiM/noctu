package wtf.raz.noctu.ui.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wtf.raz.noctu.kosync.SyncConflictPrompt
import wtf.raz.noctu.ui.components.ButtonSize
import wtf.raz.noctu.ui.components.ButtonTone
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.SyncBadge
import wtf.raz.noctu.ui.components.SyncBadgeState
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.OledWarmColors
import kotlin.math.roundToInt

/**
 * Dismissible top bar, optional non-blocking Sync Conflict banner, and bottom thumb dock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderHudOverlay(
    state: ReaderUiState,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    manualSyncRunning: Boolean,
    onManualSync: (pullOnly: Boolean) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenContents: () -> Unit,
    onOpenLayout: () -> Unit,
    onOpenBrightness: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onScrubToFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val pctInt = (state.progressPercent * 100f).roundToInt()
    var syncMenuOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.ground.copy(alpha = 0.55f)),
        )
        // Top Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(colors.surface)
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .height(54.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HudIconBtn(
                        icon = NoctuIcons.ArrowBack,
                        contentDescription = "Back to library",
                        tint = colors.ink,
                        onClick = onBack,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.book?.title.orEmpty(),
                            style = typography.bookTitle.copy(fontSize = 15.sp),
                            color = colors.inkStrong,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.book?.author.orEmpty(),
                            style = typography.uiMeta.copy(fontSize = 12.sp),
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HudIconBtn(
                        icon = if (state.isCurrentPageBookmarked) NoctuIcons.BookmarkFilled else NoctuIcons.BookmarkOutline,
                        contentDescription = "Toggle bookmark",
                        tint = if (state.isCurrentPageBookmarked) colors.accent else colors.ink,
                        onClick = onToggleBookmark,
                    )
                    Box {
                        HudIconBtn(
                            icon = NoctuIcons.RefreshSync,
                            contentDescription = "Progress sync options",
                            tint = colors.ink,
                            onClick = { syncMenuOpen = true },
                        )
                        DropdownMenu(expanded = syncMenuOpen, onDismissRequest = { syncMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Pull from server") },
                                enabled = !manualSyncRunning,
                                onClick = {
                                    syncMenuOpen = false
                                    onManualSync(true)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Upload this device’s progress") },
                                enabled = !manualSyncRunning,
                                onClick = {
                                    syncMenuOpen = false
                                    onManualSync(false)
                                },
                            )
                        }
                    }
                    HudIconBtn(
                        icon = NoctuIcons.Search,
                        contentDescription = "Search in book",
                        tint = colors.ink,
                        onClick = onOpenSearch,
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.border)
        }

        // Bottom Thumb Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = NoctuDimens.space5, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.chapterTitle,
                        style = typography.uiMeta.copy(fontSize = 12.sp),
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${state.estimatedBookPage} / ${state.estimatedTotalPages}   $pctInt%",
                        style = typography.uiMeta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = colors.inkStrong,
                    )
                }

                Slider(
                    value = state.progressPercent.coerceIn(0f, 1f),
                    onValueChange = onScrubToFraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp),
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DockButton(NoctuIcons.ListToc, "Contents", onOpenContents, Modifier.weight(1f))
                    DockButton(NoctuIcons.Sliders, "Layout", onOpenLayout, Modifier.weight(1f))
                    DockButton(NoctuIcons.Sun, "Brightness", onOpenBrightness, Modifier.weight(1f))
                    DockButton(NoctuIcons.BookmarkOutline, "Bookmarks", onOpenBookmarks, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HudIconBtn(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(NoctuDimens.radiusSm))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun DockButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(NoctuDimens.radiusSm))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = NoctuTheme.colors.ink,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = NoctuTheme.typography.uiMeta.copy(fontSize = 12.sp),
            color = NoctuTheme.colors.ink,
        )
    }
}

/** Inline Footnote popup card. */
@Composable
fun FootnotePopupCard(
    footnote: FootnotePopupState,
    onDismiss: () -> Unit,
    onJumpToEndnotes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NoctuDimens.space4)
            .clip(RoundedCornerShape(NoctuDimens.radiusMd))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusMd))
            .consumeClicks()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = footnote.label,
                style = typography.uiMeta.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = colors.accent,
            )
            Icon(
                imageVector = NoctuIcons.Close,
                contentDescription = "Close footnote",
                tint = colors.inkMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onDismiss),
            )
        }
        Text(
            text = footnote.body,
            style = typography.readingBody.copy(fontSize = 15.sp, lineHeight = 22.sp),
            color = colors.ink,
        )
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        Row(
            modifier = Modifier.clickable(onClick = onJumpToEndnotes),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Jump to endnotes",
                style = typography.uiMeta.copy(fontSize = 12.sp),
                color = colors.inkMuted,
            )
            Icon(
                imageVector = NoctuIcons.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

/** Slim bezel-hugging left-edge Extra-Dim brightness rail. */
@Composable
fun ExtraDimPill(
    levelFraction: Float,
    isExtraDim: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val pct = (levelFraction.coerceIn(0f, 1f) * 100f).roundToInt()

    Column(
        modifier = modifier
            .width(26.dp)
            .clip(RoundedCornerShape(NoctuDimens.radiusPill))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusPill))
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "$pct%",
            style = NoctuTheme.typography.uiMeta.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
            color = if (isExtraDim) colors.accent else colors.inkMuted,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(110.dp)
                .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                .background(colors.surfaceRaised),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(levelFraction.coerceIn(0.03f, 1f))
                    .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                    .background(if (isExtraDim) colors.accent else colors.inkStrong),
            )
            // 35% Extra-Dim threshold tick
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (110f * 0.35f).dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.inkStatus),
            )
        }
        Icon(
            imageVector = if (isExtraDim) NoctuIcons.Moon else NoctuIcons.Sun,
            contentDescription = null,
            tint = if (isExtraDim) colors.accent else colors.inkMuted,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
fun ReturnLinkChip(
    returnPageNumber: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val shape = RoundedCornerShape(NoctuDimens.radiusPill)
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = NoctuIcons.ArrowBack,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "Back to p. $returnPageNumber",
            style = NoctuTheme.typography.uiSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.accent,
        )
    }
}

/** Pure-black fullscreen pinch-to-zoom viewer for inline EPUB illustrations. */
@Composable
fun FullscreenImageViewer(
    viewer: ImageViewerState,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    offset = if (nextScale > 1f) offset + pan else Offset.Zero
                }
            },
    ) {
        if (viewer.bitmap != null) {
            Image(
                bitmap = viewer.bitmap,
                contentDescription = viewer.alt,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
        }
        if (viewer.alt.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                Text(
                    text = viewer.alt,
                    style = NoctuTheme.typography.uiSmall,
                    color = OledWarmColors.ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
                .size(38.dp)
                .clip(CircleShape)
                .background(OledWarmColors.surfaceRaised)
                .border(1.dp, OledWarmColors.border, CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = NoctuIcons.Close,
                contentDescription = "Close image",
                tint = OledWarmColors.inkStrong,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Lets the reader confirm a saved server position. */
@Composable
fun SyncConflictCard(
    conflict: SyncConflictPrompt,
    onJumpToRemote: () -> Unit,
    onKeepHere: () -> Unit,
    onUpload: () -> Unit,
    actionsEnabled: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val conflictPct = (conflict.remotePercent * 100f).roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NoctuDimens.space4)
            .clip(RoundedCornerShape(NoctuDimens.radiusMd))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusMd))
            .consumeClicks()
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SyncBadge(
            label = "${conflict.deviceName}  ${conflict.timestampLabel}",
            state = SyncBadgeState.CONFLICT,
        )
        Text(
            text = "Another device is ahead at $conflictPct% (p. ${conflict.remoteEstimatedPage}).",
            style = typography.uiSmall,
            color = colors.inkStrong,
        )
        if (error != null) {
            Text(error, style = typography.uiSmall, color = colors.danger)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoctuButton(
                label = "Jump to $conflictPct%",
                onClick = onJumpToRemote,
                enabled = actionsEnabled,
                tone = ButtonTone.PRIMARY,
                size = ButtonSize.SM,
            )
            NoctuButton(
                label = "Keep here",
                onClick = onKeepHere,
                enabled = actionsEnabled,
                tone = ButtonTone.GHOST,
                size = ButtonSize.SM,
            )
        }
        NoctuButton(
            label = "Upload this device’s progress",
            onClick = onUpload,
            enabled = actionsEnabled,
            tone = ButtonTone.SECONDARY,
            size = ButtonSize.SM,
        )
    }
}

/** Non-blocking banner for Reader sync errors and transient status confirmations. */
@Composable
fun SyncNoticeBanner(
    notice: SyncNoticeState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val borderColor = if (notice.isError) colors.danger else colors.border
    val textColor = if (notice.isError) colors.danger else colors.ink

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NoctuDimens.space4)
            .clip(RoundedCornerShape(NoctuDimens.radiusMd))
            .background(colors.surfaceRaised)
            .border(1.dp, borderColor, RoundedCornerShape(NoctuDimens.radiusMd))
            .clickable { onDismiss() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = notice.message,
            style = typography.uiSmall,
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        Icon(
            imageVector = NoctuIcons.Close,
            contentDescription = "Dismiss sync notice",
            tint = colors.inkMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** Compact OLED popup card for long-pressed word lookup, copy, and in-book search. */
@Composable
fun WordLookupCard(
    word: String,
    onLookup: () -> Unit,
    onCopy: () -> Unit,
    onSearchInBook: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val shape = RoundedCornerShape(NoctuDimens.radiusMd)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NoctuDimens.space4)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.border, shape)
            .consumeClicks()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = word,
                style = typography.sheetTitle.copy(fontSize = 18.sp),
                color = colors.inkStrong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Icon(
                imageVector = NoctuIcons.Close,
                contentDescription = "Close word lookup",
                tint = colors.inkMuted,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onDismiss),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NoctuButton(
                label = "Define",
                onClick = onLookup,
                tone = ButtonTone.PRIMARY,
                size = ButtonSize.SM,
                modifier = Modifier.weight(1f),
            )
            NoctuButton(
                label = "Copy",
                onClick = onCopy,
                tone = ButtonTone.SECONDARY,
                size = ButtonSize.SM,
                modifier = Modifier.weight(1f),
            )
            NoctuButton(
                label = "Search",
                onClick = onSearchInBook,
                tone = ButtonTone.SECONDARY,
                size = ButtonSize.SM,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
