package me.eternal.purrfect.action

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.ui.graphics.vector.ImageVector
import me.eternal.purrfect.ui.manager.Routes
import me.eternal.purrfect.ui.manager.pages.features.FeaturesRootSection

enum class EnumQuickActions(
    val key: String,
    val icon: ImageVector,
    val action: Routes.() -> Unit
) {
    AI_AUTO_REPLY("ai_auto_reply", Icons.Default.AutoAwesome, {
        navController.navigate(
            FeaturesRootSection.FEATURE_CONTAINER_ROUTE.replace("{name}", "auto_reply")
        )
    }),
    FILE_IMPORTS("file_imports", Icons.Default.FolderOpen, {
        fileImports.navigateReset()
    }),
    FRIEND_TRACKER("friend_tracker", Icons.Default.PersonSearch, {
        friendTracker.navigateReset()
    }),
    LOGGER_HISTORY("logger_history", Icons.Default.History, {
        loggerHistory.navigateReset()
    }),
}