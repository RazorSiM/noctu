package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Dim OLED reader footer with optional 1px progress hairline and configurable status text. */
@Composable
fun StatusLine(
    chapterText: String,
    bookText: String,
    metaText: String,
    progressFraction: Float,
    modifier: Modifier = Modifier,
    showProgressBar: Boolean = true,
    onTap: (() -> Unit)? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val clampedProgress = progressFraction.coerceIn(0f, 1f)

    val clickModifier = if (onTap != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onTap,
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.ground)
            .then(clickModifier)
            .padding(horizontal = NoctuDimens.space6)
            .padding(bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showProgressBar) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.borderSubtle),
            ) {
                if (clampedProgress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clampedProgress)
                            .height(1.dp)
                            .background(colors.accent.copy(alpha = 0.7f)),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = chapterText,
                style = typography.statusLine,
                color = colors.inkStatus,
                maxLines = 1,
            )
            Text(
                text = bookText,
                style = typography.statusLine,
                color = colors.inkStatus,
                maxLines = 1,
            )
            Text(
                text = metaText,
                style = typography.statusLine,
                color = colors.inkStatus,
                maxLines = 1,
            )
        }
    }
}
