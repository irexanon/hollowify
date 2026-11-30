package me.eternal.purrfect.ui.setup.screens.impl

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.eternal.purrfect.ui.setup.screens.SetupScreen
import me.eternal.purrfect.ui.util.ActivityLauncherHelper
import me.eternal.purrfect.ui.util.chooseFolder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SaveFolderBlobShape = GenericShape { size, _ ->
    val cx = size.width / 2f
    val cy = size.height / 2f
    val baseRadius = minOf(size.width, size.height) * 0.455f
    val amplitude = baseRadius * 0.085f
    val lobes = 5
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

class SaveFolderScreen : SetupScreen() {
    private lateinit var activityLauncherHelper: ActivityLauncherHelper

    override fun init() {
        activityLauncherHelper = ActivityLauncherHelper(context.activity!!)
    }

    @Composable
    override fun Content() {
        var showNoPickerDialog by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            showSkip?.invoke("Skip") {
                context.config.root.downloader.saveFolder.set("")
                context.sharedPreferences.edit().putBoolean("downloader_use_default_save_folder", true).apply()
                context.config.writeConfig()
                goNext()
            }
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
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(SaveFolderBlobShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Text(
                        text = "Downloads Folder",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = context.translation["setup.save_folder.description"],
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(4.dp))

                    Button(
                        onClick = {
                            activityLauncherHelper.chooseFolder(
                                onUnavailable = { showNoPickerDialog = true },
                                callback = {
                                    if (it.isBlank()) return@chooseFolder
                                    context.config.root.downloader.saveFolder.set(it)
                                    context.sharedPreferences.edit().putBoolean("downloader_use_default_save_folder", false).apply()
                                    context.config.writeConfig()
                                    goNext()
                                }
                            )
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                    ) {
                        Text(
                            text = context.translation["setup.dialogs.select_save_folder_button"],
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            context.config.root.downloader.saveFolder.set("")
                            context.sharedPreferences.edit().putBoolean("downloader_use_default_save_folder", true).apply()
                            context.config.writeConfig()
                            goNext()
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = context.translation["setup.save_folder.use_default_location_button"],
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        if (showNoPickerDialog) {
            AlertDialog(
                onDismissRequest = { showNoPickerDialog = false },
                title = { Text(context.translation["setup.save_folder.no_picker_title"]) },
                text = { Text(context.translation["setup.save_folder.no_picker_message"]) },
                dismissButton = {
                    TextButton(onClick = { showNoPickerDialog = false }) {
                        Text(context.translation["button.cancel"])
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showNoPickerDialog = false
                            context.config.root.downloader.saveFolder.set("")
                            context.sharedPreferences.edit().putBoolean("downloader_use_default_save_folder", true).apply()
                            context.config.writeConfig()
                            goNext()
                        }
                    ) {
                        Text(context.translation["setup.save_folder.use_default_button"])
                    }
                }
            )
        }
    }
}
