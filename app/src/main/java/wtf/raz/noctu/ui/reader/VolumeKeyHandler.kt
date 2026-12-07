package wtf.raz.noctu.ui.reader

import androidx.compose.runtime.staticCompositionLocalOf

/** Dispatches hardware volume key page turns when a Reader screen is active. */
class VolumeKeyDispatcher {
    var listener: ((isVolumeDown: Boolean) -> Boolean)? = null

    val isActive: Boolean
        get() = listener != null

    fun dispatch(isVolumeDown: Boolean): Boolean = listener?.invoke(isVolumeDown) == true
}

val LocalVolumeKeyDispatcher = staticCompositionLocalOf<VolumeKeyDispatcher?> { null }
