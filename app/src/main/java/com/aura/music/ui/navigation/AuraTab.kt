package com.aura.music.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.aura.music.R
import com.aura.music.ui.theme.AuraIcons

/** The three bottom-bar tabs, in display order (the bar adds a fourth item, Create, which is not a tab). */
enum class AuraTab(
    val route: String,
    @param:StringRes val label: Int,
    private val selected: () -> ImageVector,
    private val unselected: () -> ImageVector,
) {
    Home("home", R.string.tab_home, { AuraIcons.HomeFilled }, { AuraIcons.HomeOutlined }),
    Search("search", R.string.tab_search, { AuraIcons.SearchBold }, { AuraIcons.Search }),
    Library("library", R.string.tab_library, { AuraIcons.LibraryFilled }, { AuraIcons.LibraryOutlined });

    fun icon(isSelected: Boolean): ImageVector = if (isSelected) selected() else unselected()

    /** The group holding this tab's main screen and the pages opened from it. */
    val graphRoute: String get() = "tab_$route"

    companion object {
        fun fromRoute(route: String?): AuraTab? = entries.firstOrNull { it.route == route }
        fun fromGraphRoute(route: String?): AuraTab? = entries.firstOrNull { it.graphRoute == route }
    }
}
