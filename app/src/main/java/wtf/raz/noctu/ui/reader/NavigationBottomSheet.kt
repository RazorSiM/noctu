package wtf.raz.noctu.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.core.db.BookmarkEntity
import wtf.raz.noctu.epub.TocEntry
import wtf.raz.noctu.ui.components.ButtonSize
import wtf.raz.noctu.ui.components.ButtonTone
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.consumeClicks
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import kotlin.math.roundToInt

enum class NavSheetTab { CONTENTS, BOOKMARKS, SEARCH }

/** Three-tab Navigation bottom sheet (Contents, Bookmarks, Search). */
@Composable
fun NavigationBottomSheet(
    state: ReaderUiState,
    initialTab: NavSheetTab,
    onSelectTocEntry: (TocEntry) -> Unit,
    onJumpToBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectSearchMatch: (InBookSearchMatch) -> Unit,
    onJumpToPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }
    var pageInput by remember { mutableStateOf("") }

    val sheetShape = RoundedCornerShape(topStart = NoctuDimens.radiusLg, topEnd = NoctuDimens.radiusLg)
    val currentSpineHref = state.epubBook?.spine?.getOrNull(state.currentChapterIndex)?.href
    val pctInt = (state.progressPercent * 100f).roundToInt()

    Column(
        modifier = modifier
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .fillMaxHeight(0.82f)
            .heightIn(max = 700.dp)
            .clip(sheetShape)
            .background(colors.surface)
            .border(1.dp, colors.border, sheetShape)
            .consumeClicks()
            .padding(horizontal = NoctuDimens.space5, vertical = 10.dp)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                .background(colors.border),
        )
        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            NavTabHeader(
                label = "Contents",
                selected = activeTab == NavSheetTab.CONTENTS,
                onClick = { activeTab = NavSheetTab.CONTENTS },
                modifier = Modifier.weight(1f),
            )
            NavTabHeader(
                label = "Bookmarks (${state.bookmarks.size})",
                selected = activeTab == NavSheetTab.BOOKMARKS,
                onClick = { activeTab = NavSheetTab.BOOKMARKS },
                modifier = Modifier.weight(1f),
            )
            NavTabHeader(
                label = "Search",
                selected = activeTab == NavSheetTab.SEARCH,
                onClick = { activeTab = NavSheetTab.SEARCH },
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Spacer(Modifier.height(10.dp))

        Text(
            text = "${state.book?.title.orEmpty()} · ${state.estimatedTotalPages} pages · $pctInt% read",
            style = typography.uiMeta,
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (activeTab) {
                NavSheetTab.CONTENTS -> {
                    val toc = state.epubBook?.toc.orEmpty()
                    val listState = rememberLazyListState()
                    val activeTocIndex = toc.indexOfFirst { it.href == currentSpineHref && it.title == state.chapterTitle }
                        .takeIf { it >= 0 }
                        ?: toc.indexOfFirst { it.href == currentSpineHref }
                    LaunchedEffect(activeTab, activeTocIndex, toc.size) {
                        if (activeTab == NavSheetTab.CONTENTS && activeTocIndex >= 0) {
                            listState.scrollToItem((activeTocIndex - 2).coerceAtLeast(0))
                        }
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                        items(toc) { entry ->
                            val entryIndex = toc.indexOf(entry)
                            val isCurrent = entryIndex == activeTocIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectTocEntry(entry) }
                                    .then(
                                        if (isCurrent) {
                                            Modifier
                                                .background(colors.accentDim.copy(alpha = 0.25f))
                                                .padding(start = 10.dp)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(vertical = 13.dp)
                                    .padding(start = (entry.level * 14).dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = entry.title,
                                        style = typography.uiBase.copy(
                                            fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                                        ),
                                        color = if (isCurrent) colors.accent else colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isCurrent) {
                                        Text(
                                            text = "Current chapter · ${state.pagesLeftInChapter} pages left",
                                            style = typography.uiMeta,
                                            color = colors.inkMuted,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                        }
                    }
                }

                NavSheetTab.BOOKMARKS -> {
                    if (state.bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = "No bookmarks yet. Tap the bookmark icon in the reader bar to mark a page.",
                                style = typography.uiSmall,
                                color = colors.inkMuted,
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(state.bookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToBookmark(bm) }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = bm.label,
                                            style = typography.uiBase,
                                            color = colors.inkStrong,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        imageVector = NoctuIcons.Close,
                                        contentDescription = "Delete bookmark",
                                        tint = colors.inkMuted,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { onDeleteBookmark(bm.id) },
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                            }
                        }
                    }
                }

                NavSheetTab.SEARCH -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                                .background(colors.surfaceRaised)
                                .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = NoctuIcons.Search,
                                contentDescription = null,
                                tint = colors.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (state.searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search inside book…",
                                        style = typography.uiSmall,
                                        color = colors.inkMuted,
                                    )
                                }
                                BasicTextField(
                                    value = state.searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = typography.uiSmall.copy(color = colors.inkStrong),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }

                        if (state.isSearching) {
                            Text(text = "Searching…", style = typography.uiMeta, color = colors.accent)
                        }

                        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                            items(state.searchResults) { match ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectSearchMatch(match) }
                                        .padding(vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = match.chapterTitle,
                                        style = typography.uiMeta,
                                        color = colors.accent,
                                    )
                                    Text(
                                        text = match.snippet,
                                        style = typography.uiSmall,
                                        color = colors.ink,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (pageInput.isEmpty()) {
                        Text(
                            text = "Jump to page…",
                            style = typography.uiSmall,
                            color = colors.inkMuted,
                        )
                    }
                    BasicTextField(
                        value = pageInput,
                        onValueChange = { next -> pageInput = next.filter { it.isDigit() } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = typography.uiSmall.copy(color = colors.inkStrong),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = "1 – ${state.estimatedTotalPages}",
                    style = typography.uiMeta,
                    color = colors.inkMuted,
                )
            }
            NoctuButton(
                label = "Go",
                onClick = {
                    val num = pageInput.toIntOrNull()
                    if (num != null) onJumpToPage(num.coerceIn(1, state.estimatedTotalPages))
                },
                tone = ButtonTone.SECONDARY,
                size = ButtonSize.SM,
            )
        }
    }
}

@Composable
private fun NavTabHeader(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = NoctuTheme.typography.uiSmall.copy(fontWeight = FontWeight.Medium),
            color = if (selected) colors.accent else colors.inkMuted,
            modifier = Modifier.padding(vertical = 10.dp),
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.65f)
                .height(2.dp)
                .background(if (selected) colors.accent else colors.surface),
        )
    }
}
