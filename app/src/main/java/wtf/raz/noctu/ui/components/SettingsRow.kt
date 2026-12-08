package wtf.raz.noctu.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme

enum class SettingsRowTone { DEFAULT, ACCENT, DANGER }

/** Navigation or picker row for Settings. */
@Composable
fun SettingsRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: SettingsRowTone = SettingsRowTone.DEFAULT,
    showDivider: Boolean = true,
    showChevron: Boolean = true,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val titleColor = when (tone) {
        SettingsRowTone.DEFAULT -> colors.inkStrong
        SettingsRowTone.ACCENT -> colors.accent
        SettingsRowTone.DANGER -> colors.danger
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NoctuDimens.space3),
        ) {
            Text(
                text = title,
                style = typography.uiBase,
                color = titleColor,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (value.isNotEmpty()) {
                    Text(
                        text = value,
                        style = typography.uiSmall,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showChevron) {
                    Icon(
                        imageVector = NoctuIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
        }
    }
}
