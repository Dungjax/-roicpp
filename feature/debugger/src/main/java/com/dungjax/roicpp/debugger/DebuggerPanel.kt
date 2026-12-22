package com.dungjax.roicpp.debugger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dungjax.roicpp.core.ui.SelectableSection
import com.dungjax.roicpp.testrunner.TestCaseItem
import java.io.File

private enum class DebugSubTab(val label: String) {
    VARS("Vars"),
    STACK("Stack"),
    WATCH("Watch"),
    BREAKPOINTS("BPs"),
    CONSOLE("Console")
}

@Composable
fun DebuggerPanel(
    state: DebugSessionState,
    breakpointsByFile: Map<String, List<BreakpointSpec>>,
    ioMode: DebugIoMode,
    availableTestCases: List<TestCaseItem>,
    onStartDebug: () -> Unit,
    onContinue: () -> Unit,
    onPause: () -> Unit,
    onStepOver: () -> Unit,
    onStepIn: () -> Unit,
    onStepOut: () -> Unit,
    onStop: () -> Unit,
    onSelectIoMode: (DebugIoMode) -> Unit,
    onSelectFrame: (DebugStackFrame) -> Unit,
    onToggleVariable: (DebugVariable) -> Unit,
    onAddWatch: (String) -> Unit,
    onRemoveWatch: (String) -> Unit,
    onToggleBreakpointEnabled: (BreakpointSpec) -> Unit,
    onEditBreakpointCondition: (BreakpointSpec, String) -> Unit,
    onDeleteBreakpoint: (BreakpointSpec) -> Unit,
    onJumpToLocation: (filePath: String, line: Int) -> Unit,
    onEvaluateConsole: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSubTab by remember { mutableStateOf(DebugSubTab.VARS) }
    var showIoDialog by remember { mutableStateOf(false) }
    var editingBp by remember { mutableStateOf<BreakpointSpec?>(null) }

    val isActive = state.lifecycle == DebugLifecycle.STARTING ||
        state.lifecycle == DebugLifecycle.RUNNING ||
        state.lifecycle == DebugLifecycle.PAUSED
    val isPaused = state.lifecycle == DebugLifecycle.PAUSED
    val allBreakpoints = remember(breakpointsByFile) {
        breakpointsByFile.values.flatten().sortedWith(compareBy({ it.filePath }, { it.line }))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF12151B))
    ) {
        // Control Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!isActive) {
                Button(onClick = onStartDebug) {
                    Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Debug", style = MaterialTheme.typography.labelMedium)
                }
            } else {
                if (isPaused) {
                    IconButton(onClick = onContinue, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Continue", tint = Color(0xFF98C379))
                    }
                } else {
                    IconButton(onClick = onPause, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Pause, contentDescription = "Pause", tint = Color(0xFFE5C07B))
                    }
                }
                IconButton(onClick = onStepOver, enabled = isPaused, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Step Over",
                        tint = if (isPaused) Color(0xFF61AFEF) else Color(0xFF5C6370)
                    )
                }
                IconButton(onClick = onStepIn, enabled = isPaused, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.ArrowDownward,
                        contentDescription = "Step Into",
                        tint = if (isPaused) Color(0xFF61AFEF) else Color(0xFF5C6370)
                    )
                }
                IconButton(onClick = onStepOut, enabled = isPaused, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.ArrowUpward,
                        contentDescription = "Step Out",
                        tint = if (isPaused) Color(0xFF61AFEF) else Color(0xFF5C6370)
                    )
                }
                IconButton(onClick = onStop, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop Debugger", tint = Color(0xFFE06C75))
                }
            }

            val ioLabel = when (ioMode) {
                DebugIoMode.InteractivePty -> "I/O: PTY"
                is DebugIoMode.TestCaseInput -> "I/O: #${ioMode.testId}.in"
            }
            FilterChip(
                selected = ioMode is DebugIoMode.TestCaseInput,
                onClick = { showIoDialog = true },
                label = { Text(ioLabel, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
            )

            val statusText = when (state.lifecycle) {
                DebugLifecycle.IDLE -> "Idle"
                DebugLifecycle.NOT_INSTALLED -> "lldb-dap missing"
                DebugLifecycle.STARTING -> "Starting..."
                DebugLifecycle.RUNNING -> "Running"
                DebugLifecycle.PAUSED -> "Paused (${state.stopReason ?: "step"}) L${state.activeLine ?: "?"}"
                DebugLifecycle.TERMINATED -> "Terminated"
                DebugLifecycle.ERROR -> "Error"
            }
            val statusColor = when (state.lifecycle) {
                DebugLifecycle.PAUSED -> Color(0xFFE5C07B)
                DebugLifecycle.RUNNING -> Color(0xFF98C379)
                DebugLifecycle.ERROR, DebugLifecycle.NOT_INSTALLED -> Color(0xFFE06C75)
                else -> Color(0xFF9AA3B2)
            }
            Text(
                text = statusText,
                color = statusColor,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }

        // Sub-tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DebugSubTab.entries.forEach { tab ->
                val title = if (tab == DebugSubTab.BREAKPOINTS && allBreakpoints.isNotEmpty()) {
                    "${tab.label} (${allBreakpoints.size})"
                } else {
                    tab.label
                }
                FilterChip(
                    selected = activeSubTab == tab,
                    onClick = { activeSubTab = tab },
                    label = { Text(title, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
        HorizontalDivider(color = Color(0xFF282C34))

        if (!state.errorMessage.isNullOrBlank()) {
            Text(
                text = state.errorMessage,
                color = Color(0xFFE06C75),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Active Sub-tab body
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeSubTab) {
                DebugSubTab.VARS -> VariablesView(
                    scopes = state.scopes,
                    variablesByRef = state.variablesByRef,
                    expandedRefs = state.expandedVariableRefs,
                    onToggleVariable = onToggleVariable
                )

                DebugSubTab.STACK -> CallStackView(
                    frames = state.stackFrames,
                    activeFrameId = state.activeFrameId,
                    onSelectFrame = { frame ->
                        onSelectFrame(frame)
                        if (frame.filePath != null) {
                            onJumpToLocation(frame.filePath, frame.line)
                        }
                    }
                )

                DebugSubTab.WATCH -> WatchExpressionsView(
                    entries = state.watchEntries,
                    onAdd = onAddWatch,
                    onRemove = onRemoveWatch
                )

                DebugSubTab.BREAKPOINTS -> BreakpointsListView(
                    breakpoints = allBreakpoints,
                    onToggleEnabled = onToggleBreakpointEnabled,
                    onEditCondition = { editingBp = it },
                    onDelete = onDeleteBreakpoint,
                    onJump = { onJumpToLocation(it.filePath, it.line) }
                )

                DebugSubTab.CONSOLE -> DebugConsoleView(
                    lines = state.consoleLines,
                    onEvaluate = onEvaluateConsole
                )
            }
        }
    }

    if (showIoDialog) {
        DebugIoModeDialog(
            current = ioMode,
            testCases = availableTestCases,
            onSelect = {
                onSelectIoMode(it)
                showIoDialog = false
            },
            onDismiss = { showIoDialog = false }
        )
    }

    editingBp?.let { bp ->
        BreakpointConditionDialog(
            spec = bp,
            onSave = { cond ->
                onEditBreakpointCondition(bp, cond)
                editingBp = null
            },
            onDismiss = { editingBp = null }
        )
    }
}

@Composable
private fun VariablesView(
    scopes: List<DebugScope>,
    variablesByRef: Map<Int, List<DebugVariable>>,
    expandedRefs: Set<Int>,
    onToggleVariable: (DebugVariable) -> Unit
) {
    if (scopes.isEmpty()) {
        EmptyHint("Pause at a breakpoint to inspect local variables.")
        return
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        scopes.forEach { scope ->
            item(key = "scope-${scope.variablesReference}") {
                Text(
                    text = scope.name.uppercase(),
                    color = Color(0xFF61AFEF),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)
                )
            }
            val topVars = variablesByRef[scope.variablesReference].orEmpty()
            val flattened = mutableListOf<Pair<Int, DebugVariable>>()
            fun walk(list: List<DebugVariable>, depth: Int) {
                if (depth > 4) return
                for (v in list) {
                    flattened += depth to v
                    if (v.hasChildren && v.variablesReference in expandedRefs) {
                        walk(variablesByRef[v.variablesReference].orEmpty(), depth + 1)
                    }
                }
            }
            walk(topVars, 0)
            items(flattened, key = { (depth, v) -> "${scope.variablesReference}-$depth-${v.name}-${v.variablesReference}" }) { (depth, v) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = v.hasChildren) { onToggleVariable(v) }
                        .padding(start = (4 + depth * 14).dp, top = 3.dp, bottom = 3.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (v.hasChildren) {
                        val icon = if (v.variablesReference in expandedRefs) {
                            Icons.Default.ExpandMore
                        } else {
                            Icons.Default.ChevronRight
                        }
                        Icon(icon, contentDescription = null, tint = Color(0xFFABB2BF), modifier = Modifier.size(15.dp))
                    } else {
                        Spacer(Modifier.width(15.dp))
                    }
                    Text(
                        text = v.name,
                        color = Color(0xFFE06C75),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = " = ",
                        color = Color(0xFF7F848E),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    Text(
                        text = v.value,
                        color = Color(0xFF98C379),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (v.type.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = v.type,
                            color = Color(0xFF7F848E),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallStackView(
    frames: List<DebugStackFrame>,
    activeFrameId: Int?,
    onSelectFrame: (DebugStackFrame) -> Unit
) {
    if (frames.isEmpty()) {
        EmptyHint("No active call stack.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(frames, key = { it.id }) { frame ->
            val selected = frame.id == activeFrameId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (selected) Color(0x33E5C07B) else Color.Transparent)
                    .clickable { onSelectFrame(frame) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = frame.name,
                    color = if (selected) Color(0xFFE5C07B) else Color(0xFFDCDFE4),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val loc = frame.filePath?.substringAfterLast('/')?.let { "$it:${frame.line}" } ?: ""
                if (loc.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = loc,
                        color = Color(0xFF7F848E),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
            HorizontalDivider(color = Color(0xFF1F242D))
        }
    }
}

@Composable
private fun WatchExpressionsView(
    entries: List<WatchEntry>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    var expr by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = expr,
                onValueChange = { expr = it },
                placeholder = { Text("Add watch (e.g., sum, arr[i])", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (expr.isNotBlank()) {
                        onAdd(expr)
                        expr = ""
                    }
                }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = {
                if (expr.isNotBlank()) {
                    onAdd(expr)
                    expr = ""
                }
            }) {
                Icon(Icons.Default.Add, contentDescription = "Add Watch", tint = Color(0xFF61AFEF))
            }
        }
        HorizontalDivider(color = Color(0xFF282C34))
        if (entries.isEmpty()) {
            EmptyHint("No watch expressions yet.")
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(entries, key = { it.expression }) { w ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${w.expression} = ",
                            color = Color(0xFFE06C75),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                        Text(
                            text = w.result,
                            color = if (w.isError) Color(0xFFFF6E6E) else Color(0xFF98C379),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onRemove(w.expression) }, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Watch", tint = Color(0xFF7F848E), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakpointsListView(
    breakpoints: List<BreakpointSpec>,
    onToggleEnabled: (BreakpointSpec) -> Unit,
    onEditCondition: (BreakpointSpec) -> Unit,
    onDelete: (BreakpointSpec) -> Unit,
    onJump: (BreakpointSpec) -> Unit
) {
    if (breakpoints.isEmpty()) {
        EmptyHint("Tap '● BP' on the symbol bar or tap a gutter dot to add a breakpoint.")
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(breakpoints, key = { "${it.filePath}:${it.line}" }) { bp ->
            val dotColor = when {
                !bp.enabled -> Color(0xFF5C6370)
                bp.isConditional -> Color(0xFFE5C07B)
                else -> Color(0xFFE06C75)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onJump(bp) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = bp.enabled,
                    onCheckedChange = { onToggleEnabled(bp) },
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${File(bp.filePath).name}:${bp.line}",
                        color = Color(0xFFDCDFE4),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                    if (bp.isConditional) {
                        Text(
                            text = "when: ${bp.condition}",
                            color = Color(0xFFE5C07B),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = { onEditCondition(bp) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Set Condition", tint = Color(0xFFABB2BF), modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onDelete(bp) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Breakpoint", tint = Color(0xFFE06C75), modifier = Modifier.size(16.dp))
                }
            }
            HorizontalDivider(color = Color(0xFF1F242D))
        }
    }
}

@Composable
private fun DebugConsoleView(
    lines: List<DebugConsoleLine>,
    onEvaluate: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            items(lines) { line ->
                val color = when (line.category) {
                    "stderr" -> Color(0xFFE06C75)
                    "system" -> Color(0xFF61AFEF)
                    "console" -> Color(0xFFE5C07B)
                    else -> Color(0xFFDCDFE4)
                }
                SelectableSection {
                    Text(
                        text = line.text,
                        color = color,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
        HorizontalDivider(color = Color(0xFF282C34))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val submit = {
                if (input.isNotBlank()) {
                    onEvaluate(input)
                    input = ""
                }
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Evaluate C++ expression...", style = MaterialTheme.typography.bodySmall) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = submit) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Evaluate", tint = Color(0xFF61AFEF))
            }
        }
    }
}

@Composable
private fun DebugIoModeDialog(
    current: DebugIoMode,
    testCases: List<TestCaseItem>,
    onSelect: (DebugIoMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Debug Program I/O Mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(DebugIoMode.InteractivePty) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = current is DebugIoMode.InteractivePty,
                        onClick = { onSelect(DebugIoMode.InteractivePty) }
                    )
                    Column {
                        Text("Interactive PTY Terminal", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Attach stdin/stdout to Run tab for interactive cin/cout",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (testCases.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Or redirect stdin from Test Case (.in):", style = MaterialTheme.typography.labelLarge)
                    testCases.forEach { tc ->
                        val selected = current is DebugIoMode.TestCaseInput && current.testId == tc.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(DebugIoMode.TestCaseInput(tc.id, tc.inputFile)) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelect(DebugIoMode.TestCaseInput(tc.id, tc.inputFile)) }
                            )
                            Text("Test #${tc.name} (${tc.inputFile.name})", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun BreakpointConditionDialog(
    spec: BreakpointSpec,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var condition by remember(spec) { mutableStateOf(spec.condition) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Conditional Breakpoint (${File(spec.filePath).name}:${spec.line})") },
        text = {
            OutlinedTextField(
                value = condition,
                onValueChange = { condition = it },
                label = { Text("Condition expression (blank = always stop)") },
                placeholder = { Text("e.g., i == 5 || sum > 100") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(condition.trim()) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EmptyHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color(0xFF7F848E),
            style = MaterialTheme.typography.bodySmall
        )
    }
}
