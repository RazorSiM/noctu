package wtf.raz.noctu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

enum class ButtonTone { PRIMARY, SECONDARY, GHOST, DANGER }

enum class ButtonSize { MD, SM }

/** Flat, zero-elevation action button. */
@Composable
fun NoctuButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: ButtonTone = ButtonTone.PRIMARY,
    size: ButtonSize = ButtonSize.MD,
    enabled: Boolean = true,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    val containerColor = when (tone) {
        ButtonTone.PRIMARY -> colors.accent
        ButtonTone.SECONDARY, ButtonTone.DANGER -> colors.surfaceRaised
        ButtonTone.GHOST -> Color.Transparent
    }
    val contentColor = when (tone) {
        ButtonTone.PRIMARY -> colors.ground
        ButtonTone.SECONDARY -> colors.inkStrong
        ButtonTone.GHOST -> colors.inkMuted
        ButtonTone.DANGER -> colors.danger
    }
    val border = when (tone) {
        ButtonTone.SECONDARY, ButtonTone.DANGER -> BorderStroke(1.dp, colors.border)
        ButtonTone.PRIMARY, ButtonTone.GHOST -> null
    }
    val height = if (size == ButtonSize.MD) 44.dp else 32.dp
    val horizontalPad = if (size == ButtonSize.MD) NoctuDimens.space5 else NoctuDimens.space3
    val textStyle = if (size == ButtonSize.MD) typography.uiBase else typography.uiSmall

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(height)
            .defaultMinSize(minWidth = 1.dp, minHeight = height),
        shape = RoundedCornerShape(NoctuDimens.radiusSm),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor.copy(alpha = 0.4f),
            disabledContentColor = contentColor.copy(alpha = 0.4f),
        ),
        border = border,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 0.dp),
    ) {
        Text(
            text = label,
            style = textStyle.copy(
                fontWeight = if (tone == ButtonTone.PRIMARY) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
