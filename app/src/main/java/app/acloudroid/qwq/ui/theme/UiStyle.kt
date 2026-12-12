package app.acloudroid.qwq.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import app.acloudroid.qwq.R

/**
 * Top-level UI design language selectable by the user.
 *
 *  - [MATERIAL]: Material 3 (Glimpse / Monet)
 *  - [MIUIX]: HyperOS / Miuix (`top.yukonga.miuix.kmp`)
 *  - [ONE_UI]: Pure-Compose One UI 8/9 skin
 *  - [MATERIAL1]: Classic Material Design 1 (Android 5.0–7.1 Lollipop/Nougat paper & shadow)
 */
enum class UiStyle(
    @get:StringRes val labelRes: Int,
    val storageKey: String,
    val isSelectable: Boolean = true
) {
    MATERIAL(R.string.ui_style_material, "material", isSelectable = true),
    MIUIX(R.string.ui_style_miuix, "miuix", isSelectable = true),
    ONE_UI(R.string.ui_style_one_ui, "one_ui", isSelectable = true),
    MATERIAL1(R.string.ui_style_material1, "material1", isSelectable = true);

    companion object {
        val selectableEntries: List<UiStyle>
            get() = entries.filter { it.isSelectable }

        fun fromStorageKey(key: String?): UiStyle {
            if (key.isNullOrBlank()) return MATERIAL
            return entries.firstOrNull {
                it.storageKey.equals(key, ignoreCase = true) || it.name.equals(key, ignoreCase = true)
            }?.takeIf { it.isSelectable } ?: MATERIAL
        }
    }
}

val LocalUiStyle = staticCompositionLocalOf { UiStyle.MATERIAL }
