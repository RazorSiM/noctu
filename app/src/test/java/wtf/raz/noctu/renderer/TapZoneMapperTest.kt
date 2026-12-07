package wtf.raz.noctu.renderer

import org.junit.Assert.assertEquals
import org.junit.Test
import wtf.raz.noctu.core.prefs.TapZonePreset

class TapZoneMapperTest {
    @Test
    fun centerBandAlwaysTogglesHudAcrossPresets() {
        for (preset in TapZonePreset.entries) {
            assertEquals(TapAction.TOGGLE_HUD, TapZoneMapper.resolveTap(0.50f, 0.50f, preset))
            assertEquals(TapAction.TOGGLE_HUD, TapZoneMapper.resolveTap(0.30f, 0.30f, preset))
        }
    }

    @Test
    fun rightLeftAndSymmetricalPresetsRouteEdgesCorrectly() {
        assertEquals(TapAction.PREV_PAGE, TapZoneMapper.resolveTap(0.15f, 0.50f, TapZonePreset.RIGHT_HANDED))
        assertEquals(TapAction.NEXT_PAGE, TapZoneMapper.resolveTap(0.85f, 0.50f, TapZonePreset.RIGHT_HANDED))
        assertEquals(TapAction.NEXT_PAGE, TapZoneMapper.resolveTap(0.50f, 0.15f, TapZonePreset.RIGHT_HANDED))

        assertEquals(TapAction.NEXT_PAGE, TapZoneMapper.resolveTap(0.15f, 0.50f, TapZonePreset.LEFT_HANDED))
        assertEquals(TapAction.PREV_PAGE, TapZoneMapper.resolveTap(0.85f, 0.50f, TapZonePreset.LEFT_HANDED))

        assertEquals(TapAction.PREV_PAGE, TapZoneMapper.resolveTap(0.20f, 0.85f, TapZonePreset.SYMMETRICAL))
        assertEquals(TapAction.NEXT_PAGE, TapZoneMapper.resolveTap(0.80f, 0.85f, TapZonePreset.SYMMETRICAL))
    }
}
