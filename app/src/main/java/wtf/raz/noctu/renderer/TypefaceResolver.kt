package wtf.raz.noctu.renderer

import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import wtf.raz.noctu.R
import wtf.raz.noctu.core.prefs.BundledFont
import wtf.raz.noctu.core.prefs.LayoutPreferences
import java.io.File

/** Resolves bundled or user-imported Typeface assets and applies variable weight axes. */
object TypefaceResolver {
    fun resolve(context: Context?, prefs: LayoutPreferences): Typeface {
        if (prefs.font == BundledFont.CUSTOM && !prefs.customFontPath.isNullOrBlank()) {
            val file = File(prefs.customFontPath)
            if (file.exists()) {
                runCatching { Typeface.createFromFile(file) }.getOrNull()?.let { return it }
            }
        }

        val fallback = if (prefs.font == BundledFont.DM_SANS) Typeface.SANS_SERIF else Typeface.SERIF
        if (context == null) return fallback

        val resId = when (prefs.font) {
            BundledFont.LITERATA, BundledFont.CUSTOM -> R.font.literata
            BundledFont.SOURCE_SERIF -> R.font.source_serif_4
            BundledFont.DM_SANS -> R.font.dm_sans
        }
        return runCatching { ResourcesCompat.getFont(context, resId) }.getOrNull() ?: fallback
    }

    fun applyWeightVariation(paint: TextPaint, weight: Int) {
        val clamped = weight.coerceIn(100, 900)
        runCatching {
            paint.fontVariationSettings = "'wght' $clamped"
        }
    }
}
