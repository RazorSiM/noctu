package wtf.raz.noctu.renderer

import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat
import wtf.raz.noctu.R
import wtf.raz.noctu.core.prefs.BundledFont
import wtf.raz.noctu.core.prefs.LayoutPreferences
import wtf.raz.noctu.ui.theme.DmSansFamily
import wtf.raz.noctu.ui.theme.LiterataFamily
import wtf.raz.noctu.ui.theme.SourceSerifFamily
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

    fun resolveComposeFontFamily(
        font: BundledFont,
        customFontPath: String?,
    ): FontFamily = when (font) {
        BundledFont.LITERATA -> LiterataFamily
        BundledFont.SOURCE_SERIF -> SourceSerifFamily
        BundledFont.DM_SANS -> DmSansFamily
        BundledFont.CUSTOM -> {
            val file = customFontPath?.takeIf { it.isNotBlank() }?.let(::File)
            if (file != null && file.exists()) resolveCustomFontFamily(file) else LiterataFamily
        }
    }

    fun resolveCustomFontFamily(file: File): FontFamily =
        runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrNull() ?: LiterataFamily

    fun applyWeightVariation(paint: TextPaint, weight: Int) {
        val clamped = weight.coerceIn(100, 900)
        runCatching {
            paint.fontVariationSettings = "'wght' $clamped"
        }
    }
}
