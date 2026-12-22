package com.dungjax.roicpp.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dungjax.roicpp.core.ui.CopyIconButton

@Composable
fun TerminalPanel(
    activeTab: TerminalTabKind,
    sessions: Map<TerminalTabKind, TerminalSessionState>,
    onSelectTab: (TerminalTabKind) -> Unit,
    onStartShell: () -> Unit,
    onSendInput: (TerminalTabKind, String) -> Unit,
    onSendInterrupt: (TerminalTabKind) -> Unit,
    onKill: (TerminalTabKind) -> Unit,
    onClear: (TerminalTabKind) -> Unit,
    modifier: Modifier = Modifier
) {
    val current = sessions[activeTab] ?: TerminalSessionState(activeTab)
    var inputLine by remember(activeTab) { mutableStateOf("") }
    val scrollState = rememberScrollState()

    LaunchedEffect(current.output.length) {
        scrollState.scrollTo(scrollState.maxValue)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF12151B))
    ) {
        // Terminal sub-toolbar: Run / Shell tabs + Extra Keys
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TerminalTabKind.entries.forEach { tab ->
                val state = sessions[tab]
                FilterChip(
                    selected = activeTab == tab,
                    onClick = {
                        onSelectTab(tab)
                        if (tab == TerminalTabKind.SHELL && state?.isRunning != true) {
                            onStartShell()
                        }
                    },
                    label = {
                        val indicator = if (state?.isRunning == true) " ●" else ""
                        Text("${tab.title}$indicator", style = MaterialTheme.typography.labelMedium)
                    }
                )
            }

            TextButton(onClick = { onSendInterrupt(activeTab) }) {
                Text("Ctrl+C", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
            TextButton(onClick = { onSendInput(activeTab, "\t") }) {
                Text("TAB", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
            TextButton(onClick = { onSendInput(activeTab, "\u001B[A") }) {
                Text("↑", fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            }
            TextButton(onClick = { onSendInput(activeTab, "\u001B[B") }) {
                Text("↓", fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            }

            if (activeTab == TerminalTabKind.SHELL && !current.isRunning) {
                IconButton(onClick = onStartShell) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Start Shell", tint = Color(0xFF98C379))
                }
            }
            if (current.isRunning) {
                IconButton(onClick = { onKill(activeTab) }) {
                    Icon(Icons.Default.Stop, contentDescription = "Kill Process", tint = Color(0xFFE06C75))
                }
            }
            CopyIconButton(
                text = current.output,
                contentDescription = "Copy Terminal Output",
                tint = Color(0xFFABB2BF),
                iconSize = 18.dp
            )
            IconButton(onClick = { onClear(activeTab) }) {
                Icon(Icons.Default.ClearAll, contentDescription = "Clear Terminal", tint = Color(0xFFABB2BF))
            }
        }

        HorizontalDivider(color = Color(0xFF282C34))

        // Scrollable ANSI output area
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text(
                text = current.output.ifEmpty {
                    if (activeTab == TerminalTabKind.RUN) {
                        "Tap Run (▶) to compile and execute your C++ program here."
                    } else {
                        "Interactive shell ready. Type commands (e.g., clang++ --version, ls, pwd)."
                    }
                },
                color = Color(0xFFDCDFE4),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            )
        }

        HorizontalDivider(color = Color(0xFF282C34))

        // Interactive stdin input bar (for cin / shell commands)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val submitLine = {
                onSendInput(activeTab, inputLine + "\n")
                inputLine = ""
            }
            OutlinedTextField(
                value = inputLine,
                onValueChange = { inputLine = it },
                placeholder = {
                    Text(
                        text = if (activeTab == TerminalTabKind.RUN) "Send stdin (cin)..." else "Enter shell command...",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submitLine() }),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            )
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = submitLine) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send input", tint = Color(0xFF61AFEF))
            }
        }
    }
}
