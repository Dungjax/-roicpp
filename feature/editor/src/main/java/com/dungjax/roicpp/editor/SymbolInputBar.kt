package com.dungjax.roicpp.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val CPP_SYMBOLS = listOf(
    "TAB" to "    ",
    "{" to "{",
    "}" to "}",
    "(" to "(",
    ")" to ")",
    "[" to "[",
    "]" to "]",
    ";" to ";",
    "<" to "<",
    ">" to ">",
    "::" to "::",
    "->" to "->",
    "<<" to "<<",
    ">>" to ">>",
    "#" to "#",
    "\"" to "\"",
    "//" to "//",
    "&" to "&",
    "*" to "*",
    "=" to "="
)

@Composable
fun SymbolInputBar(
    onInsertSymbol: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFormatCode: (() -> Unit)? = null,
    onHoverInfo: (() -> Unit)? = null,
    onGoToDefinition: (() -> Unit)? = null,
    onToggleBreakpoint: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
            IconButton(onClick = onRedo) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
            }
            if (onToggleBreakpoint != null) {
                TextButton(onClick = onToggleBreakpoint) {
                    Text(
                        text = "● BP",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = androidx.compose.ui.graphics.Color(0xFFE06C75)
                    )
                }
            }
            if (onFormatCode != null) {
                IconButton(onClick = onFormatCode) {
                    Icon(Icons.AutoMirrored.Filled.FormatAlignLeft, contentDescription = "Format (clang-format)")
                }
            }
            if (onHoverInfo != null) {
                TextButton(onClick = onHoverInfo) {
                    Text("Hover", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            if (onGoToDefinition != null) {
                TextButton(onClick = onGoToDefinition) {
                    Text("Def", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            for ((label, insertText) in CPP_SYMBOLS) {
                TextButton(
                    onClick = { onInsertSymbol(insertText) }
                ) {
                    Text(
                        text = label,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
