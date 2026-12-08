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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

/** Hairline-separated settings or layout toggle row with OLED pill switch. */
@Composable
fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showDivider: Boolean = true,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val pillShape = RoundedCornerShape(NoctuDimens.radiusPill)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NoctuDimens.space3),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = typography.uiBase,
                    color = colors.inkStrong,
                )
                if (!subtitle.isNullOrEmpty()) {
                    Text(
                        text = subtitle,
                        style = typography.uiMeta,
                        color = colors.inkMuted,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(22.dp)
                    .clip(pillShape)
                    .background(if (checked) colors.inkStrong else colors.surfaceRaised)
                    .border(
                        width = 1.dp,
                        color = if (checked) colors.inkStrong else colors.border,
                        shape = pillShape,
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = if (checked) 18.dp else 2.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (checked) colors.ground else colors.inkMuted),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        }
    }
}
