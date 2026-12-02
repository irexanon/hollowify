package rex.insta.enhancer.ui.manager.pages.features

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import rex.insta.enhancer.R
import rex.insta.enhancer.common.ui.theme.LocalPurrfectSkin
import rex.insta.enhancer.ui.manager.Routes

internal object ConfigImportSkinPalette {
    val glowPrimary: Color @Composable get() = LocalPurrfectSkin.current.glowPrimary
    val glowSecondary: Color @Composable get() = LocalPurrfectSkin.current.glowSecondary
    val backgroundGradient: Brush @Composable get() = LocalPurrfectSkin.current.backgroundGradient
    val cardOverlay: Brush @Composable get() = LocalPurrfectSkin.current.cardOverlay
    val textPrimary: Color @Composable get() = LocalPurrfectSkin.current.textPrimary
    val textSecondary: Color @Composable get() = LocalPurrfectSkin.current.textSecondary
    val cardOverlayColor: Color @Composable get() = LocalPurrfectSkin.current.cardOverlayColor
}

class ConfigImportConfirmationScreen : Routes.Route() {
    override val translation by lazy { context.translation.getCategory("manager.features.config_import") }

    private data class ImportedFeature(
        val category: String,
        val name: String,
        val key: String,
        val value: Any,
        val indentation: Int
    )

    private inner class ConfigParser {
        fun parse(configJson: String): Map<String, List<ImportedFeature>> {
            val featureList = mutableListOf<ImportedFeature>()
            val root = runCatching { JSONObject(configJson) }.getOrNull() ?: return emptyMap()
            val igObj = root.optJSONObject("instagram") ?: root

            fun parseProperties(categoryKey: String, niceCategoryName: String, properties: JSONObject, prefix: String, indent: Int) {
                for (key in properties.keys()) {
                    val value = properties.get(key)
                    val currentPrefix = if (prefix.isEmpty()) key else "$prefix.$key"
                    val translationPath = "features.properties.instagram.properties.$categoryKey.properties.${currentPrefix.split('.').joinToString(".properties.")}.name"
                    if (value is JSONObject && value.has("state") && value.has("properties")) {
                        val featureName = context.translation.getOrNull(translationPath) ?: key
                        featureList.add(ImportedFeature(niceCategoryName, featureName, key, value.getBoolean("state"), indent))
                        parseProperties(categoryKey, niceCategoryName, value.getJSONObject("properties"), currentPrefix, indent + 1)
                    } else if (value is JSONObject && value.has("properties")) {
                        parseProperties(categoryKey, niceCategoryName, value.getJSONObject("properties"), currentPrefix, indent)
                    } else if (value is JSONObject) {
                        parseProperties(categoryKey, niceCategoryName, value, currentPrefix, indent + 1)
                    } else {
                        val featureName = context.translation.getOrNull(translationPath) ?: key
                        featureList.add(ImportedFeature(niceCategoryName, featureName, key, value, indent))
                    }
                }
            }

            for (categoryKey in igObj.keys()) {
                val value = igObj.get(categoryKey)
                if (value is JSONObject) {
                    val niceCategoryName = context.translation.getOrNull("features.properties.instagram.properties.$categoryKey.name")
                        ?: categoryKey.replace('_', ' ').replaceFirstChar { it.uppercase() }
                    if (value.has("properties")) {
                        parseProperties(categoryKey, niceCategoryName, value.getJSONObject("properties"), "", 0)
                    } else {
                        parseProperties(categoryKey, niceCategoryName, value, "", 0)
                    }
                }
            }
            return featureList.groupBy { it.category }
        }

        fun parseValue(featureKey: String, value: Any): Any {
            fun innerParse(v: Any): String {
                if (v is String) {
                    if (v.isBlank()) return "Empty"
                    return context.translation.getOrNull("features.options.$featureKey.$v") ?: v
                }
                return v.toString()
            }
            return when (value) {
                is Boolean -> if (value) (translation.getOrNull("enabled") ?: "Enabled") else (translation.getOrNull("disabled") ?: "Disabled")
                is JSONArray -> (0 until value.length()).map { innerParse(value.get(it)) }
                else -> innerParse(value)
            }
        }
    }

    @Composable
    private fun NumberBubble(number: Int) {
        Surface(
            shape = CircleShape,
            color = ConfigImportSkinPalette.textPrimary.copy(alpha = 0.08f),
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        ConfigImportSkinPalette.glowPrimary.copy(alpha = 0.5f),
                        ConfigImportSkinPalette.glowSecondary.copy(alpha = 0.4f)
                    )
                )
            )
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(number.toString(), color = ConfigImportSkinPalette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = {
        val avenirNext = remember { FontFamily(Font(R.font.avenir_next_medium, FontWeight.Medium)) }
        val parser = remember { ConfigParser() }
        val rawImportJson = remember { routes.configJsonForImport }
        val featuresByCategory = remember(rawImportJson) {
            rawImportJson?.let { parser.parse(it) } ?: emptyMap()
        }
        val expandedState = remember { mutableStateMapOf<String, Boolean>() }
        val importLabel = translation.getOrNull("confirm_button") ?: "Confirm Import"

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ConfigImportSkinPalette.backgroundGradient)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = ConfigImportSkinPalette.cardOverlayColor,
                    shadowElevation = 12.dp,
                    border = BorderStroke(
                        1.dp,
                        Brush.linearGradient(
                            listOf(
                                ConfigImportSkinPalette.glowPrimary.copy(alpha = 0.55f),
                                ConfigImportSkinPalette.glowSecondary.copy(alpha = 0.45f)
                            )
                        )
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .background(ConfigImportSkinPalette.cardOverlay, RoundedCornerShape(24.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { routes.navController.popBackStack() },
                            modifier = Modifier.testTag("import_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = ConfigImportSkinPalette.textPrimary
                            )
                        }
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = translation.getOrNull("title") ?: "Import Confirmation",
                                color = ConfigImportSkinPalette.textPrimary,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp,
                                fontFamily = avenirNext
                            )
                        }
                        Spacer(Modifier.width(48.dp))
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (featuresByCategory.isEmpty()) {
                        item {
                            Text(
                                text = "No Instagram configuration entries detected in this file.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ConfigImportSkinPalette.textSecondary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    items(featuresByCategory.toList()) { (category, features) ->
                        val isExpanded = expandedState[category] ?: false
                        val rotationState by animateFloatAsState(targetValue = if (isExpanded) 180f else 0f, label = "rotation")

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedState[category] = !isExpanded },
                            shape = RoundedCornerShape(18.dp),
                            color = ConfigImportSkinPalette.cardOverlayColor,
                            border = BorderStroke(
                                1.dp,
                                if (isExpanded) Brush.linearGradient(
                                    listOf(
                                        ConfigImportSkinPalette.glowPrimary.copy(alpha = 0.6f),
                                        ConfigImportSkinPalette.glowSecondary.copy(alpha = 0.5f)
                                    )
                                ) else SolidColor(ConfigImportSkinPalette.textPrimary.copy(alpha = 0.12f))
                            )
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = category,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.sp,
                                        color = if (isExpanded) ConfigImportSkinPalette.glowPrimary else ConfigImportSkinPalette.textPrimary,
                                        fontFamily = avenirNext,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { expandedState[category] = !isExpanded }) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "Expand",
                                            modifier = Modifier.graphicsLayer(rotationZ = rotationState),
                                            tint = ConfigImportSkinPalette.textPrimary.copy(alpha = 0.6f)
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = isExpanded) {
                                    Column(
                                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        features.forEach { feature ->
                                            val parsedValue = parser.parseValue(feature.key, feature.value)
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = (feature.indentation * 12).dp)
                                            ) {
                                                Text(
                                                    text = feature.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = ConfigImportSkinPalette.textPrimary
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                if (parsedValue is List<*>) {
                                                    parsedValue.forEachIndexed { itemIndex, item ->
                                                        Row(
                                                            modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            NumberBubble(itemIndex + 1)
                                                            Text(
                                                                text = item.toString(),
                                                                fontSize = 13.sp,
                                                                color = ConfigImportSkinPalette.textSecondary
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    Text(
                                                        text = parsedValue.toString(),
                                                        fontSize = 13.sp,
                                                        color = ConfigImportSkinPalette.textSecondary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                ConfigImportSkinPalette.cardOverlayColor.copy(alpha = 0.95f)
                            )
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                Button(
                    onClick = {
                        rawImportJson?.let { json ->
                            runCatching {
                                ScopedConfigJson.importInstagramConfig(context, json)
                            }.onSuccess {
                                context.shortToast("Settings imported successfully")
                                routes.configJsonForImport = null
                                context.coroutineScope.launch(Dispatchers.Main) {
                                    routes.features.navigateReset()
                                }
                            }.onFailure { err ->
                                context.longToast("Import failed: ${err.message ?: "Unknown error"}")
                            }
                        }
                    },
                    enabled = !rawImportJson.isNullOrBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("confirm_import_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        ConfigImportSkinPalette.glowPrimary,
                                        ConfigImportSkinPalette.glowSecondary
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = importLabel,
                            color = ConfigImportSkinPalette.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            fontFamily = avenirNext
                        )
                    }
                }
            }
        }
    }
}
