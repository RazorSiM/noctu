package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Editorial underline tab item with optional tabular count (replaces bordered filter pills). */
@Composable
fun EditorialTabItem(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: String? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography

    Box(
        modifier = modifier
            .height(40.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
                color = if (active) colors.inkStrong else colors.inkMuted,
                maxLines = 1,
            )
            if (!count.isNullOrEmpty()) {
                Text(
                    text = count,
                    style = typography.uiMeta,
                    color = (if (active) colors.inkStrong else colors.inkMuted).copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
        }
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(colors.accent),
            )
        }
    }
}
