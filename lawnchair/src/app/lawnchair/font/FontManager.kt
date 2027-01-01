package app.lawnchair.font

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.core.content.res.use
import androidx.lifecycle.lifecycleScope
import app.lawnchair.preferences.BasePreferenceManager
import app.lawnchair.preferences.PreferenceManager
import app.lawnchair.util.lookupLifecycleOwner
import app.lawnchair.util.runOnMainThread
import com.android.launcher3.R
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.SafeCloseable
import javax.inject.Inject
import kotlinx.coroutines.launch

@LauncherAppSingleton
class FontManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : SafeCloseable {

    private val fontCache = FontCache.INSTANCE.get(context)

    private val specMap = createFontMap()

    private val variableFonts = mutableMapOf<String, FontCache.Font>()

    private fun createFontMap(): Map<Int, FontSpec> {
        val sansSerif = Typeface.SANS_SERIF
        val sansSerifMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        val prefs = PreferenceManager.getInstance(context)
        return mapOf(
            R.id.font_base_icon to FontSpec(prefs.fontWorkspace, sansSerif, fontCache.uiText),
            R.id.font_button to FontSpec(prefs.fontHeadingMedium, sansSerifMedium, fontCache.uiMedium),
            R.id.font_heading to FontSpec(prefs.fontHeading, sansSerif, fontCache.uiRegular),
            R.id.font_heading_medium to FontSpec(prefs.fontHeadingMedium, sansSerif, fontCache.uiMedium),
            R.id.font_body to FontSpec(prefs.fontBody, sansSerif, fontCache.uiText),
            R.id.font_body_medium to FontSpec(prefs.fontBodyMedium, sansSerif, fontCache.uiTextMedium),
        )
    }

    private fun isCustomized(@IdRes type: Int): Boolean {
        val spec = specMap[type] ?: return false
        return spec.font != spec.defaultFont
    }

    @IdRes
    private fun fontTypeForVariableFamily(fontFamily: String?): Int {
        if (fontFamily == null || !fontFamily.startsWith("variable-")) return -1
        val role = fontFamily.removePrefix("variable-")
        return when {
            role.startsWith("display-") || role.startsWith("headline-") -> R.id.font_heading
            role.startsWith("title-") -> R.id.font_heading_medium
            role.startsWith("body-medium") -> R.id.font_body_medium
            role.startsWith("body-") -> R.id.font_body
            role.startsWith("label-") -> R.id.font_base_icon
            else -> -1
        }
    }

    fun overrideFont(textView: TextView, attrs: AttributeSet?) {
        try {
            val context = textView.context
            var fontType = -1
            var fontWeight = -1
            var ap = -1
            var fontFamily: String? = null
            context.obtainStyledAttributes(
                attrs,
                R.styleable.CustomFont,
            ).use { a ->
                fontType = a.getResourceId(R.styleable.CustomFont_customFontType, -1)
                fontWeight = a.getInt(R.styleable.CustomFont_customFontWeight, -1)
                ap = a.getResourceId(R.styleable.CustomFont_android_textAppearance, -1)
            }
            context.obtainStyledAttributes(attrs, FONT_FAMILY_ATTR).use { a ->
                fontFamily = a.getString(0)
            }

            if (ap != -1) {
                context.obtainStyledAttributes(ap, R.styleable.CustomFont).use { a ->
                    if (fontType == -1) {
                        fontType = a.getResourceId(R.styleable.CustomFont_customFontType, -1)
                    }
                    if (fontWeight == -1) {
                        fontWeight = a.getInt(R.styleable.CustomFont_customFontWeight, -1)
                    }
                }
                if (fontFamily == null) {
                    context.obtainStyledAttributes(ap, FONT_FAMILY_ATTR).use { a ->
                        fontFamily = a.getString(0)
                    }
                }
            }

            if (fontType != -1 && isCustomized(fontType)) {
                setCustomFont(textView, fontType, fontWeight)
                return
            }

            val mappedVariableType = fontTypeForVariableFamily(fontFamily)
            if (mappedVariableType != -1 && isCustomized(mappedVariableType)) {
                setCustomFont(textView, mappedVariableType, fontWeight)
                return
            }

            val gsfAxes = GoogleSansFlexVariableFont.axesFor(fontFamily)
            if (gsfAxes != null) {
                val font = variableFonts.getOrPut(fontFamily!!) {
                    fontCache.googleSansFlexVariable(gsfAxes)
                }
                applyFont(textView, font)
                return
            }

            if (fontType != -1) {
                setCustomFont(textView, fontType, fontWeight)
                return
            }

            val fallbackType = if (textView is android.widget.Button) R.id.font_button else R.id.font_body
            if (isCustomized(fallbackType)) {
                setCustomFont(textView, fallbackType, fontWeight)
            }
        } catch (_: Exception) {
        }
    }

    @JvmOverloads
    fun setCustomFont(textView: TextView, @IdRes type: Int, style: Int = -1) {
        val spec = specMap[type] ?: return
        applyFont(textView, spec.font.createWithWeight(style), spec.fallback)
    }

    private fun applyFont(textView: TextView, font: FontCache.Font, fallback: Typeface? = null) {
        val lifecycleOwner = textView.context.lookupLifecycleOwner() ?: return
        lifecycleOwner.lifecycleScope.launch {
            val typeface = fontCache.getTypeface(font) ?: fallback ?: return@launch
            runOnMainThread {
                textView.typeface = typeface
            }
        }
    }

    override fun close() {
        TODO("Not yet implemented")
    }

    class FontSpec(
        val loader: () -> FontCache.Font,
        val fallback: Typeface,
        val defaultFont: FontCache.Font,
    ) {
        constructor(
            pref: BasePreferenceManager.FontPref,
            fallback: Typeface,
            defaultFont: FontCache.Font,
        ) : this(pref::get, fallback, defaultFont)

        val font get() = loader()
    }

    companion object {
        @JvmField
        val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getFontManager)

        private val FONT_FAMILY_ATTR = intArrayOf(android.R.attr.fontFamily)
    }
}
