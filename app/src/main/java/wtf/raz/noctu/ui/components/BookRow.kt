package wtf.raz.noctu.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

enum class BookRowStatus { UNREAD, READING, FINISHED }

/** Dense Library row displaying book cover, title, author, and reading progress. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookRow(
    title: String,
    author: String,
    progressLabel: String,
    meta: String,
    progressFraction: Float,
    status: BookRowStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    coverBitmap: ImageBitmap? = null,
    coverTone: CoverTone = CoverTone.fromSeed(title),
    trailingContent: @Composable (() -> Unit)? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val progressColor = when (status) {
        BookRowStatus.FINISHED -> colors.ok
        BookRowStatus.READING, BookRowStatus.UNREAD -> colors.inkMuted
    }
    val clampedProgress = progressFraction.coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.ground)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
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
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = title,
                        style = typography.bookTitle,
                        color = colors.inkStrong,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = progressLabel,
                        style = typography.uiMeta.copy(fontWeight = FontWeight.Medium),
                        color = progressColor,
                        maxLines = 1,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = author,
                        style = typography.uiSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = meta,
                        style = typography.uiMeta,
                        color = colors.inkStatus,
                        maxLines = 1,
                    )
                }

                if (status != BookRowStatus.UNREAD) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(NoctuDimens.radiusPill))
                            .background(colors.surfaceRaised),
                    ) {
                        if (clampedProgress > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(clampedProgress)
                                    .height(2.dp)
                                    .background(if (status == BookRowStatus.FINISHED) colors.ok else colors.accent),
                            )
                        }
                    }
                }
            }
            trailingContent?.invoke()
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
    }
}
