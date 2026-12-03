package app.acloudroid.qwq.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import app.acloudroid.qwq.R

/**
 * Top-level UI design language selectable by the user.
 *
 * Designed from day one for three-way coexistence:
 *  - [MATERIAL]: Material 3 (Glimpse / Monet)
 *  - [MIUIX]: HyperOS / Miuix (`top.yukonga.miuix.kmp`)
 *  - [ONE_UI]: Pure-Compose One UI 8/9 skin (reserved for Phase 4)
 */
enum class UiStyle(
    @get:StringRes val labelRes: Int,
    val storageKey: String,
    val isSelectable: Boolean = true
) {
    MATERIAL(R.string.ui_style_material, "material", isSelectable = true),
    MIUIX(R.string.ui_style_miuix, "miuix", isSelectable = true),
    ONE_UI(R.string.ui_style_one_ui, "one_ui", isSelectable = true);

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
