package me.eternal.purrfect.core.ui.menu

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import me.eternal.purrfect.core.event.events.impl.AddViewEvent
import me.eternal.purrfect.core.features.Feature
import me.eternal.purrfect.core.features.impl.COFOverride
import me.eternal.purrfect.core.ui.menu.impl.*
import me.eternal.purrfect.core.util.ktx.getIdentifier
import kotlin.reflect.KClass

@SuppressLint("DiscouragedApi")
class MenuViewInjector : Feature("MenuViewInjector") {
    private val menuMap by lazy {
        arrayOf(
            SettingsMenu(),
            NewChatActionMenu(),
            OperaContextActionMenu(),
            OperaViewerIcons(),
            FriendFeedInfoMenu(),
            ChatActionMenu(),
            SettingsGearInjector(),
        ).associateBy {
            it.context = context
            it.menuViewInjector = this
            it::class
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T: AbstractMenu> menu(menuClass: KClass<T>): T? {
        return menuMap[menuClass] as? T
    }

    override fun init() {
        onNextActivityCreate(defer = true) {
            menuMap.values.forEach { it.init() }
            val newChatActionMenu = menuMap[NewChatActionMenu::class] as NewChatActionMenu
            val viewAddedMenus: Array<AbstractMenu> = listOfNotNull(
                menuMap[FriendFeedInfoMenu::class],
                menuMap[OperaContextActionMenu::class],
                menuMap[OperaViewerIcons::class],
            ).toTypedArray()

            context.event.subscribe(AddViewEvent::class) { event ->
                for (menu in viewAddedMenus) {
                    menu.onViewAdded(event)
                }

                val childView: View = event.view
                val childClassName = childView.javaClass.name

                if (context.isDeveloper && childClassName.endsWith("ActionMenuChatItemContainer")) {
                    childView.post {
                        (event.parent.parent as? ViewGroup)?.addView(
                            newChatActionMenu.createDebugInfoView(context.mainActivity ?: return@post).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    gravity = Gravity.TOP or Gravity.START
                                }
                            }, 0
                        )
                    }
                }

                if (childClassName.endsWith("ChatActionMenuComponent")) {
                    newChatActionMenu.handle(event)
                }
            }
        }
    }
}
