package wtf.raz.noctu.ui.reader

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import wtf.raz.noctu.renderer.PageElement
import wtf.raz.noctu.renderer.RenderedPage
import wtf.raz.noctu.ui.theme.NoctuTheme
import kotlin.math.roundToInt

/**
 * Pure Canvas renderer drawing pre-paginated `StaticLayout` slices and inline images
 * directly onto OLED ground with zero WebView overhead.
 */
@Composable
fun ReaderPageCanvas(
    page: RenderedPage?,
    horizontalMarginPx: Float,
    verticalMarginPx: Float,
    imageBitmaps: Map<String, ImageBitmap>,
    dimImages: Boolean,
    modifier: Modifier = Modifier,
    highlightedWordBounds: RectF? = null,
) {
    val colors = NoctuTheme.colors
    val dimFilter = remember(dimImages) {
        if (!dimImages) {
            null
        } else {
            val scale = 0.80f
            ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, 0f,
                        0f, scale, 0f, 0f, 0f,
                        0f, 0f, scale, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
    }
    val quotePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground),
    ) {
        if (page == null) return@Canvas

        for (element in page.elements) {
            when (element) {
                is PageElement.TextSlice -> {
                    val layout = element.layout
                    val sliceTopInLayout = layout.getLineTop(element.startLine)
                    val sliceBottomInLayout = layout.getLineBottom(element.endLine)
                    val drawX = horizontalMarginPx + element.leftOffsetPx
                    val drawY = verticalMarginPx + element.topPx

                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        if (element.isBlockquote && element.accentBarColor != null) {
                            quotePaint.color = element.accentBarColor
                            quotePaint.strokeWidth = 2f * density
                            val barX = horizontalMarginPx + 4f * density
                            native.drawLine(
                                barX,
                                drawY + 2f * density,
                                barX,
                                drawY + element.heightPx - 2f * density,
                                quotePaint,
                            )
                        }

                        native.withSave {
                            translate(drawX, drawY - sliceTopInLayout)
                            clipRect(
                                0,
                                sliceTopInLayout,
                                layout.width,
                                sliceBottomInLayout,
                            )
                            layout.draw(this)
                        }
                    }
                }

                is PageElement.ImageSlice -> {
                    val bitmap = imageBitmaps[element.href]
                    val left = (horizontalMarginPx + element.leftPx).roundToInt()
                    val top = (verticalMarginPx + element.topPx).roundToInt()
                    val width = element.widthPx.roundToInt().coerceAtLeast(1)
                    val height = element.heightPx.roundToInt().coerceAtLeast(1)
                    if (bitmap != null) {
                        drawImage(
                            image = bitmap,
                            dstOffset = IntOffset(left, top),
                            dstSize = IntSize(width, height),
                            colorFilter = dimFilter,
                        )
                    } else {
                        drawRect(
                            color = colors.surfaceRaised,
                            topLeft = Offset(left.toFloat(), top.toFloat()),
                            size = androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat()),
                        )
                    }
                }

                is PageElement.RuleSlice -> {
                    drawLine(
                        color = colors.border,
                        start = Offset(horizontalMarginPx + element.leftPx, verticalMarginPx + element.yPx),
                        end = Offset(horizontalMarginPx + element.rightPx, verticalMarginPx + element.yPx),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }

        if (highlightedWordBounds != null) {
            val pad = 3.dp.toPx()
            drawRoundRect(
                color = colors.accent.copy(alpha = 0.24f),
                topLeft = Offset(highlightedWordBounds.left - pad, highlightedWordBounds.top - pad / 2f),
                size = Size(
                    (highlightedWordBounds.width() + pad * 2f).coerceAtLeast(1f),
                    (highlightedWordBounds.height() + pad).coerceAtLeast(1f),
                ),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
        }
    }
}
