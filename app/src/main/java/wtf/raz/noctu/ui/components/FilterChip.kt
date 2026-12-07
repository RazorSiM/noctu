package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Pill filter chip with optional tabular count. */
@Composable
fun NoctuFilterChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: String? = null,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val shape = RoundedCornerShape(NoctuDimens.radiusPill)

    Row(
        modifier = modifier
            .height(32.dp)
            .clip(shape)
            .background(if (active) colors.accentDim else colors.surface)
            .border(
                width = 1.dp,
                color = if (active) colors.accent else colors.border,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = NoctuDimens.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val textColor = if (active) colors.accent else colors.inkMuted
        Text(
            text = label,
            style = typography.uiSmall.copy(fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 1,
        )
        if (!count.isNullOrEmpty()) {
            Text(
                text = count,
                style = typography.uiMeta,
                color = textColor.copy(alpha = 0.75f),
                maxLines = 1,
            )
        }
    }
}
