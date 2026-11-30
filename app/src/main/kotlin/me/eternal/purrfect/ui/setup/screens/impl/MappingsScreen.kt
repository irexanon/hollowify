package me.eternal.purrfect.ui.setup.screens.impl

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.eternal.purrfect.ui.setup.SetupPreferences
import me.eternal.purrfect.ui.setup.screens.SetupScreen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SetupMappingsBlobShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val baseRadius = minOf(size.width, size.height) * 0.455f
    val amplitude = baseRadius * 0.085f
    val lobes = 6
    val steps = 96
    for (i in 0..steps) {
        val angle = (2.0 * PI * i / steps) - (PI / 2.0)
        val r = baseRadius + (amplitude * cos(lobes * angle)).toFloat()
        val x = cx + (r * cos(angle)).toFloat()
        val y = cy + (r * sin(angle)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

class MappingsScreen(
    private val autoStartWhenInstalled: Boolean = false
) : SetupScreen() {

    private enum class MappingUiState {
        CHECKING,
        SNAPCHAT_NOT_INSTALLED,
        READY_TO_GENERATE,
        GENERATING,
        COMPLETED_WITH_WARNINGS,
        FAILED
    }

    @Composable
    override fun Content() {
        val coroutineScope = rememberCoroutineScope()
        val translation = context.translation

        var uiState by remember { mutableStateOf(MappingUiState.CHECKING) }
        var detectedVersion by remember { mutableStateOf<String?>(null) }
        var detectedVersionCode by remember { mutableStateOf<Long?>(null) }
        var statusMessage by remember { mutableStateOf<String?>(null) }
        var generationJob by remember { mutableStateOf<Job?>(null) }

        fun skipMappings() {
            generationJob?.cancel()
            generationJob = null
            SetupPreferences.markMappingsSkipped(
                context.sharedPreferences,
                detectedVersionCode ?: -1L
            )
            goNext()
        }

        fun generateMappings() {
            if (uiState == MappingUiState.GENERATING) return
            uiState = MappingUiState.GENERATING
            statusMessage = null
            allowNext(false)

            generationJob = coroutineScope.launch(Dispatchers.IO) {
                runCatching {
                    context.mappings.init(context.androidContext)
                    val pkgInfo = context.mappings.getSnapchatPackageInfo()
                    if (pkgInfo == null) {
                        withContext(Dispatchers.Main) {
                            detectedVersion = null
                            detectedVersionCode = null
                            uiState = MappingUiState.SNAPCHAT_NOT_INSTALLED
                            allowNext(true)
                        }
                        return@launch
                    }
                    detectedVersionCode = pkgInfo.longVersionCode
                    val warnings = context.mappings.refresh()
                    SetupPreferences.clearMappingsSkipped(context.sharedPreferences)
                    withContext(Dispatchers.Main) {
                        if (warnings.isNotEmpty()) {
                            statusMessage = translation.format(
                                "setup.mappings.warnings_info",
                                "count" to warnings.size.toString(),
                                "warnings" to warnings.joinToString("\n")
                            ).also {
                                context.log.warn(it)
                            }
                            uiState = MappingUiState.COMPLETED_WITH_WARNINGS
                            allowNext(true)
                        } else {
                            goNext()
                        }
                    }
                }.onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) return@onFailure
                    context.log.error("Failed to generate mappings", error)
                    withContext(Dispatchers.Main) {
                        statusMessage = (translation.getOrNull("setup.mappings.generate_failure")
                            ?: "An error occurred while generating mappings.") +
                            (error.message?.let { "\n\n$it" } ?: "")
                        uiState = MappingUiState.FAILED
                        allowNext(true)
                    }
                }
            }
        }

        fun checkSnapchatInstallation() {
            uiState = MappingUiState.CHECKING
            coroutineScope.launch(Dispatchers.IO) {
                runCatching { context.mappings.init(context.androidContext) }
                val pkgInfo = context.mappings.getSnapchatPackageInfo()
                withContext(Dispatchers.Main) {
                    if (pkgInfo == null) {
                        detectedVersion = null
                        detectedVersionCode = null
                        uiState = MappingUiState.SNAPCHAT_NOT_INSTALLED
                        showSkip?.invoke("Skip") { skipMappings() }
                        allowNext(true)
                    } else {
                        detectedVersion = pkgInfo.versionName ?: pkgInfo.longVersionCode.toString()
                        detectedVersionCode = pkgInfo.longVersionCode
                        if (autoStartWhenInstalled) {
                            generateMappings()
                        } else {
                            uiState = MappingUiState.READY_TO_GENERATE
                            allowNext(false)
                        }
                    }
                }
            }
        }

        LaunchedEffect(Unit) {
            checkSnapchatInstallation()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (uiState) {
                        MappingUiState.CHECKING -> {
                            CircularProgressIndicator(modifier = Modifier.size(44.dp), strokeWidth = 4.dp)
                            Text(
                                text = "Checking Snapchat...",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Detecting installed version before scanning hooks.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }

                        MappingUiState.SNAPCHAT_NOT_INSTALLED -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(SetupMappingsBlobShape)
                                    .background(MaterialTheme.colorScheme.errorContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Text(
                                text = "Snapchat Not Installed",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Install Snapchat first and generate mappings later from Settings, or skip for now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { checkSnapchatInstallation() },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("mappings_recheck_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Recheck")
                                }
                                Button(
                                    onClick = { skipMappings() },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("mappings_skip_primary_button")
                                ) {
                                    Text("Skip")
                                }
                            }
                        }

                        MappingUiState.READY_TO_GENERATE -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(SetupMappingsBlobShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Text(
                                text = "Snapchat Detected",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            detectedVersion?.let { ver ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = "Version $ver",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Generate mappings now so Hollowify hooks match your Snapchat build, or skip and generate them later.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { generateMappings() },
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("mappings_start_button")
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Generate Mappings", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        MappingUiState.GENERATING -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(SetupMappingsBlobShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                    strokeWidth = 3.5.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Text(
                                text = translation.getOrNull("setup.mappings.dialog") ?: "Generating Mappings...",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            detectedVersion?.let { ver ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = "Snapchat v$ver",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = translation.getOrNull("setup.mappings.progress_hint")
                                    ?: "Keep Hollowify open while mappings are generated.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        }

                        MappingUiState.COMPLETED_WITH_WARNINGS -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(SetupMappingsBlobShape)
                                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Text(
                                text = "Mappings Ready",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = statusMessage ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { goNext() },
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Continue", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        MappingUiState.FAILED -> {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(SetupMappingsBlobShape)
                                    .background(MaterialTheme.colorScheme.errorContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            Text(
                                text = "Mapping Failed",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = statusMessage ?: "An unexpected error occurred.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { generateMappings() },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("Retry")
                                }
                                Button(
                                    onClick = { skipMappings() },
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("Skip")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
