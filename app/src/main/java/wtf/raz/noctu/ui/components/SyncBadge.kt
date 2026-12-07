package wtf.raz.noctu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import wtf.raz.noctu.ui.theme.NoctuTheme

enum class SyncBadgeState { SYNCED, PENDING, CONFLICT, OFFLINE }

/** Compact kosync status indicator dot and timestamp label. */
@Composable
fun SyncBadge(
    label: String,
    state: SyncBadgeState,
    modifier: Modifier = Modifier,
) {
    val colors = NoctuTheme.colors
    val dotColor = when (state) {
        SyncBadgeState.SYNCED -> colors.ok
        SyncBadgeState.PENDING, SyncBadgeState.CONFLICT -> colors.accent
        SyncBadgeState.OFFLINE -> colors.inkMuted
    }
    val textColor = if (state == SyncBadgeState.CONFLICT) colors.accent else colors.inkMuted

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = label,
            style = NoctuTheme.typography.uiMeta,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
