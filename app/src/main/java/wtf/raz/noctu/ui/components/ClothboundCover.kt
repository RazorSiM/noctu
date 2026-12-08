package wtf.raz.noctu.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wtf.raz.noctu.ui.theme.LiterataFamily
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import wtf.raz.noctu.ui.theme.OledWarmColors

private val MONOGRAM_SKIP_WORDS = setOf("the", "a", "an", "of", "and", "or", "in", "on", "to")

/** Extracts a crisp 1–2 letter uppercase monogram for small clothbound fallback covers. */
fun buildBookMonogram(title: String): String {
    val words = title
        .split(Regex("[^A-Za-z0-9]+"))
        .filter { it.isNotEmpty() }
    if (words.isEmpty()) return "BK"
    val significant = words.filterNot { it.lowercase() in MONOGRAM_SKIP_WORDS }
        .ifEmpty { words }
    return if (significant.size >= 2) {
        "${significant[0].first().uppercaseChar()}${significant[1].first().uppercaseChar()}"
    } else {
        significant[0].take(2).uppercase()
    }
}

enum class CoverTone(
    val top: Color,
    val bottom: Color,
) {
    INDIGO(Color(0xFF1E2738), Color(0xFF101520)),
    RUST(Color(0xFF3A1F1C), Color(0xFF1E100E)),
    FOREST(Color(0xFF1B2C23), Color(0xFF0E1712)),
    SLATE(Color(0xFF252830), Color(0xFF131519)),
    OCHRE(Color(0xFF352A17), Color(0xFF1A150B)),
    ;

    companion object {
        fun fromSeed(seed: String): CoverTone {
            val idx = (seed.hashCode() and Int.MAX_VALUE) % entries.size
            return entries[idx]
        }
    }
}

/**
 * Renders extracted EPUB cover art if present, or a bespoke clothbound cover with a gilt spine rule.
 */
@Composable
fun ClothboundCover(
    title: String,
    modifier: Modifier = Modifier,
    coverBitmap: ImageBitmap? = null,
    tone: CoverTone = CoverTone.fromSeed(title),
    width: Dp = 44.dp,
    height: Dp = 66.dp,
    author: String? = null,
) {
    val colors = NoctuTheme.colors
    val shape = RoundedCornerShape(NoctuDimens.radiusXs)

    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(shape)
            .border(1.dp, colors.border, shape),
    ) {
        if (coverBitmap != null) {
            Image(
                bitmap = coverBitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(tone.top, tone.bottom))),
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = if (width > 60.dp) 7.dp else 5.dp)
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(colors.accent.copy(alpha = 0.38f)),
                )
                if (width <= 60.dp) {
                    Text(
                        text = buildBookMonogram(title),
                        fontFamily = LiterataFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.8.sp,
                        color = OledWarmColors.ink.copy(alpha = 0.88f),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(start = 3.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, top = 12.dp, end = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = title,
                                fontFamily = LiterataFamily,
                                fontSize = 11.sp,
                                lineHeight = 14.5.sp,
                                color = OledWarmColors.ink.copy(alpha = 0.88f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!author.isNullOrEmpty()) {
                                Text(
                                    text = author,
                                    style = NoctuTheme.typography.uiMeta.copy(fontSize = 9.sp),
                                    color = OledWarmColors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(1.dp)
                                .background(colors.accent.copy(alpha = 0.55f)),
                        )
                    }
                }
            }
        }
    }
}
