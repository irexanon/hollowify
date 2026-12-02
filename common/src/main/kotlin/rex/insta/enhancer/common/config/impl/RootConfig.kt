package rex.insta.enhancer.common.config.impl

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import rex.insta.enhancer.common.config.ConfigContainer
import rex.insta.enhancer.common.config.ConfigFlag

class UISettings : ConfigContainer() {
    val hapticFeedback = boolean("haptic_feedback", true)
}

class RootConfig : ConfigContainer() {
    val instagram = container("instagram", InstagramConfig()) { icon = Icons.Default.PhotoCamera }
    val uiSettings = container("ui_settings", UISettings()) { addFlags(ConfigFlag.HIDDEN) }
}
