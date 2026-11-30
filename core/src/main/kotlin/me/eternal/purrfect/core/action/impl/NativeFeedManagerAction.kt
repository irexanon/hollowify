package me.eternal.purrfect.core.action.impl

import me.eternal.purrfect.core.action.AbstractAction
import me.eternal.purrfect.core.features.impl.ui.NativeFeedManager

class NativeFeedManagerAction : AbstractAction() {
    override fun run() {
        context.feature(NativeFeedManager::class).enterSelectionMode()
    }
}
