package wtf.raz.noctu.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/** Consumes pointer taps without drawing a ripple so sheets/cards do not leak clicks to backdrops. */
@Composable
fun Modifier.consumeClicks(): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClick = {},
)
