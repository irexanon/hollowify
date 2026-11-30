package me.eternal.purrfect.ui.manager.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.eternal.purrfect.common.ui.theme.PurrfectColorSet

fun Modifier.aetherClickable(
    onClick: () -> Unit
): Modifier = this.clickable(onClick = onClick)

fun Modifier.aetherGlass(
    skin: PurrfectColorSet,
    cornerRadius: Dp = 12.dp,
    topStart: Dp = cornerRadius,
    topEnd: Dp = cornerRadius,
    bottomStart: Dp = cornerRadius,
    bottomEnd: Dp = cornerRadius,
    focusFactor: Float = 1.0f
): Modifier = composed {
    val shape = RoundedCornerShape(
        topStart = topStart,
        topEnd = topEnd,
        bottomStart = bottomStart,
        bottomEnd = bottomEnd
    )
    this
        .background(MaterialTheme.colorScheme.surfaceContainerLow, shape)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape)
}
