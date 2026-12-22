package com.dungjax.roicpp.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Wraps display text content in a Compose SelectionContainer so users can long-press
 * to select and copy text safely without wrapping recycled LazyColumn containers.
 */
@Composable
fun SelectableSection(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    SelectionContainer(modifier = modifier, content = content)
}

/**
 * Compact one-tap copy button that copies [text] to the system clipboard and briefly
 * displays a checkmark icon for visual confirmation.
 */
@Composable
fun CopyIconButton(
    text: String,
    contentDescription: String = "Copy to clipboard",
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    iconSize: Dp = 16.dp
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    IconButton(
        onClick = {
            if (text.isNotEmpty()) {
                clipboard.setText(AnnotatedString(text))
                copied = true
            }
        },
        modifier = modifier.size(iconSize + 12.dp)
    ) {
        Icon(
            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
            contentDescription = contentDescription,
            tint = if (copied) MaterialTheme.colorScheme.secondary else tint,
            modifier = Modifier.size(iconSize)
        )
    }
}
