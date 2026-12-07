package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import wtf.raz.noctu.ui.theme.NoctuTheme

enum class NoctuTab { LIBRARY, CATALOGS }

/** Two-tab OLED bottom navigation bar for Library and Catalogs. */
@Composable
fun BottomNav(
    activeTab: NoctuTab,
    onSelectTab: (NoctuTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.ground)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
        ) {
            BottomNavTabItem(
                label = "Library",
                icon = NoctuIcons.BookOpen,
                selected = activeTab == NoctuTab.LIBRARY,
                onClick = { onSelectTab(NoctuTab.LIBRARY) },
            )
            BottomNavTabItem(
                label = "Catalogs",
                icon = NoctuIcons.Globe,
                selected = activeTab == NoctuTab.CATALOGS,
                onClick = { onSelectTab(NoctuTab.CATALOGS) },
            )
        }
    }
}

@Composable
private fun RowScope.BottomNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val tint = if (selected) colors.accent else colors.inkMuted

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(36.dp)
                    .height(2.dp)
                    .background(colors.accent),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = NoctuTheme.typography.uiMeta.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = tint,
            )
        }
    }
}
