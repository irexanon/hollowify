package me.eternal.purrfect.common.ui

import android.content.Context
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.InvertColors // AMOLED icon
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.eternal.purrfect.common.bridge.wrapper.LocaleWrapper

@Composable
fun EditNoteTextField(
    modifier: Modifier = Modifier,
    primaryColor: Color,
    placeholder: String,
    content: String?,
    setContent: (String) -> Unit
) {
    TextField(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 180.dp)
            .then(modifier),
        value = content ?: "",
        colors = TextFieldDefaults.colors(
            unfocusedContainerColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = primaryColor
        ),
        onValueChange = {
            setContent(it)
        },
        shape = MaterialTheme.shapes.medium,
        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, color = primaryColor),
        placeholder = { Text(text = placeholder, fontSize = 12.sp) }
    )
}

@Composable
fun TopBarActionButton(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    text: String,
    onClick: () -> Unit = {}
) {
    ElevatedButton(
        modifier = modifier,
        onClick = onClick
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ){
            Icon(icon, contentDescription = null)
            Text(text = text, overflow = TextOverflow.Ellipsis)
        }
    }
}

fun cardShape(groupSize: Int, index: Int): androidx.compose.foundation.shape.RoundedCornerShape {
    val outer = 16.dp
    val inner = 4.dp
    return when {
        groupSize <= 1 -> androidx.compose.foundation.shape.RoundedCornerShape(outer)
        index == 0 -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = outer,
            topEnd = outer,
            bottomStart = inner,
            bottomEnd = inner
        )
        index == groupSize - 1 -> androidx.compose.foundation.shape.RoundedCornerShape(
            topStart = inner,
            topEnd = inner,
            bottomStart = outer,
            bottomEnd = outer
        )
        else -> androidx.compose.foundation.shape.RoundedCornerShape(inner)
    }
}

