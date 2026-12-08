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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

sealed interface CatalogRowAction {
    data object Download : CatalogRowAction
    data class Downloading(val percent: Int) : CatalogRowAction
    data object Open : CatalogRowAction
}

/** OPDS feed row displaying book metadata and download/open action. */
@Composable
fun CatalogBookRow(
    title: String,
    author: String,
    meta: String,
    action: CatalogRowAction,
    onRowClick: () -> Unit,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverBitmap: ImageBitmap? = null,
    coverTone: CoverTone = CoverTone.fromSeed(title),
    downloadError: String? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val btnShape = RoundedCornerShape(NoctuDimens.radiusSm)

    val (pillLabel, pillBg, pillBorder, pillText) = when (action) {
        CatalogRowAction.Download -> Quad(
            "Download",
            colors.surfaceRaised,
            colors.border,
            colors.inkStrong,
        )
        is CatalogRowAction.Downloading -> Quad(
            "${action.percent}%",
            Color.Transparent,
            colors.accent,
            colors.accent,
        )
        CatalogRowAction.Open -> Quad(
            "Open",
            Color.Transparent,
            colors.border,
            colors.accent,
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.ground)
            .clickable(onClick = onRowClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NoctuDimens.space5, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ClothboundCover(
                title = title,
                coverBitmap = coverBitmap,
                tone = coverTone,
                width = 46.dp,
                height = 69.dp,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = typography.bookTitle,
                    color = colors.inkStrong,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = author,
                    style = typography.uiSmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = meta,
                    style = typography.uiMeta,
                    color = colors.inkStatus,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (downloadError != null) {
                    Text(downloadError, style = typography.uiMeta, color = colors.danger)
                }
            }

            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(btnShape)
                    .background(pillBg)
                    .border(1.dp, pillBorder, btnShape)
                    .clickable(enabled = action !is CatalogRowAction.Downloading, onClick = onActionClick)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = pillLabel,
                    style = typography.uiMeta.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = pillText,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
