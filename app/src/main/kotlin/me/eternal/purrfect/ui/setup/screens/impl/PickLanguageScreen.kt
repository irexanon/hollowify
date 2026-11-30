package me.eternal.purrfect.ui.setup.screens.impl

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.eternal.purrfect.common.bridge.wrapper.LocaleWrapper
import me.eternal.purrfect.ui.setup.screens.SetupScreen
import java.util.Locale

class PickLanguageScreen : SetupScreen() {
    private val availableLocales by lazy {
        LocaleWrapper.fetchAvailableLocales(context.androidContext)
    }

    private lateinit var selectedLocaleState: MutableState<String>

    private fun getLocaleDisplayName(locale: String): String {
        val displayLocale = when (locale) {
            "zh-Hans" -> Locale.forLanguageTag("zh-Hans")
            "zh_TW" -> Locale.TRADITIONAL_CHINESE
            else -> try {
                Locale.forLanguageTag(locale.replace('_', '-'))
            } catch (e: Exception) {
                Locale.getDefault()
            }
        }
        return displayLocale.getDisplayName(Locale.getDefault())
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }

    private fun reloadTranslation(selectedLocale: String) {
        context.translation.reload(selectedLocale, isSetup = true)
    }

    private fun setLocale(locale: String) {
        with(context) {
            config.locale = locale
            config.writeConfig()
            reloadTranslation(locale)
        }
    }

    override fun onLeave() {
        context.config.locale = selectedLocaleState.value
        context.config.writeConfig()
    }

    override fun init() {
        val deviceLocale = Locale.getDefault().toString()
        val initialLocale = availableLocales.firstOrNull { locale -> locale == deviceLocale }
            ?: LocaleWrapper.DEFAULT_LOCALE
        context.config.locale = initialLocale
        reloadTranslation(initialLocale)
    }

    @Composable
    override fun Content() {
        LaunchedEffect(Unit) { allowNext(true) }
        val listSize = availableLocales.size

        selectedLocaleState = remember { mutableStateOf(context.config.locale) }
        var selectedLocaleValue by selectedLocaleState

        fun handleLocaleSelection(locale: String) {
            selectedLocaleValue = locale
            setLocale(locale)
            reloadTranslation(locale)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(availableLocales) { index, locale ->
                val isSelected = locale == selectedLocaleValue
                val shape = when {
                    listSize <= 1 -> RoundedCornerShape(24.dp)
                    index == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
                    index == listSize - 1 -> RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
                    else -> RoundedCornerShape(8.dp)
                }
                val bg by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    animationSpec = tween(160),
                    label = "lang_bg_$locale"
                )

                Surface(
                    onClick = { handleLocaleSelection(locale) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = shape,
                    color = bg,
                    border = if (isSelected) {
                        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        null
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = getLocaleDisplayName(locale),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
