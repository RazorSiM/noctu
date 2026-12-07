package wtf.raz.noctu.renderer

import wtf.raz.noctu.core.prefs.TapZonePreset

enum class TapAction {
    NEXT_PAGE,
    PREV_PAGE,
    TOGGLE_HUD,
}

/** Maps normalized screen tap coordinates `(0..1, 0..1)` to Reader actions by handedness preset. */
object TapZoneMapper {
    fun resolveTap(
        xFraction: Float,
        yFraction: Float,
        preset: TapZonePreset,
    ): TapAction {
        val x = xFraction.coerceIn(0f, 1f)
        val y = yFraction.coerceIn(0f, 1f)

        if (x in 0.28f..0.72f && y in 0.25f..0.75f) {
            return TapAction.TOGGLE_HUD
        }

        return when (preset) {
            TapZonePreset.RIGHT_HANDED -> if (x < 0.30f) TapAction.PREV_PAGE else TapAction.NEXT_PAGE
            TapZonePreset.LEFT_HANDED -> if (x > 0.70f) TapAction.PREV_PAGE else TapAction.NEXT_PAGE
            TapZonePreset.SYMMETRICAL -> if (x < 0.50f) TapAction.PREV_PAGE else TapAction.NEXT_PAGE
        }
    }
}
