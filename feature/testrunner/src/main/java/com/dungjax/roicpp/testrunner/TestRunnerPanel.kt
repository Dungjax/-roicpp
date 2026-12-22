package com.dungjax.roicpp.testrunner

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dungjax.roicpp.core.ui.SelectableSection
import java.util.Locale

@Composable
fun TestRunnerPanel(
    targetName: String,
    cases: List<TestCaseItem>,
    judgeConfig: JudgeConfig,
    results: Map<String, TestCaseResult>,
    summary: JudgeSuiteSummary?,
    isRunning: Boolean,
    activeDetail: TestCaseResult?,
    onRunAll: () -> Unit,
    onRunSingle: (TestCaseItem) -> Unit,
    onAddCase: (name: String?, input: String, expected: String) -> Unit,
    onUpdateCase: (TestCaseItem, input: String, expected: String) -> Unit,
    onDeleteCase: (TestCaseItem) -> Unit,
    onSaveConfig: (JudgeConfig) -> Unit,
    onShowDetail: (TestCaseResult) -> Unit,
    onDismissDetail: () -> Unit,
    modifier: Modifier = Modifier
) {
    var editingCase by remember { mutableStateOf<TestCaseItem?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF12151B))
    ) {
        // Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onRunAll,
                enabled = !isRunning && cases.isNotEmpty()
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("Run All", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = { showAddDialog = true },
                enabled = !isRunning
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Test", style = MaterialTheme.typography.labelMedium)
            }

            IconButton(onClick = { showConfigDialog = true }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Tune, contentDescription = "Judge Config", tint = Color(0xFFABB2BF))
            }

            if (summary != null && summary.total > 0) {
                val allPassed = summary.passed == summary.total
                val badgeColor = if (allPassed) Color(0xFF98C379) else Color(0xFFE06C75)
                Surface(
                    color = badgeColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = buildString {
                            append("Pass ${summary.passed}/${summary.total}")
                            if (summary.maxWallTimeMs > 0) append(" · ${summary.maxWallTimeMs} ms")
                            if (summary.peakRssKb > 0) append(" · ${formatMemory(summary.peakRssKb)}")
                        },
                        color = badgeColor,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else {
                Text(
                    text = ".roicpp/tests/$targetName · ${judgeConfig.timeLimitMs}ms / ${judgeConfig.memoryLimitMb}MB",
                    color = Color(0xFF7F848E),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        HorizontalDivider(color = Color(0xFF282C34))

        if (cases.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No test cases for target '$targetName' yet.",
                        color = Color(0xFFABB2BF),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Stored as 01.in / 01.out under .roicpp/tests/$targetName/ for easy Git sync.",
                        color = Color(0xFF7F848E),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create First Test Case")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(cases, key = { it.id }) { tc ->
                    val res = results[tc.id]
                    val verdict = res?.verdict ?: JudgeVerdict.PENDING
                    TestCaseRowCard(
                        item = tc,
                        verdict = verdict,
                        result = res,
                        isRunningSuite = isRunning,
                        onRun = { onRunSingle(tc) },
                        onEdit = { editingCase = tc },
                        onViewDetail = { if (res != null) onShowDetail(res) },
                        onDelete = { onDeleteCase(tc) }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        TestCaseEditorDialog(
            title = "Add Test Case",
            initialName = "",
            initialInput = "",
            initialExpected = "",
            allowNameEdit = true,
            onSave = { name, input, expected ->
                onAddCase(name.ifBlank { null }, input, expected)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    editingCase?.let { tc ->
        TestCaseEditorDialog(
            title = "Edit Test ${tc.name}",
            initialName = tc.name,
            initialInput = tc.input,
            initialExpected = tc.expectedOutput,
            allowNameEdit = false,
            onSave = { _, input, expected ->
                onUpdateCase(tc, input, expected)
                editingCase = null
            },
            onDismiss = { editingCase = null }
        )
    }

    if (showConfigDialog) {
        JudgeConfigDialog(
            initial = judgeConfig,
            onSave = {
                onSaveConfig(it)
                showConfigDialog = false
            },
            onDismiss = { showConfigDialog = false }
        )
    }

    if (activeDetail != null) {
        TestResultDetailDialog(
            result = activeDetail,
            onDismiss = onDismissDetail
        )
    }
}

@Composable
private fun TestCaseRowCard(
    item: TestCaseItem,
    verdict: JudgeVerdict,
    result: TestCaseResult?,
    isRunningSuite: Boolean,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onViewDetail: () -> Unit,
    onDelete: () -> Unit
) {
    val (badgeBg, badgeFg) = verdictColors(verdict)
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E222A)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = result != null && verdict != JudgeVerdict.RUNNING) { onViewDetail() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = badgeBg,
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier.width(46.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    if (verdict == JudgeVerdict.RUNNING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = badgeFg
                        )
                    } else {
                        Text(
                            text = verdict.badge,
                            color = badgeFg,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Test #${item.name}",
                    color = Color(0xFFE6EDF3),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                val subtitle = if (result != null && verdict != JudgeVerdict.RUNNING && verdict != JudgeVerdict.PENDING) {
                    if (verdict == JudgeVerdict.CE) {
                        "Compilation failed — tap to inspect log"
                    } else {
                        "${result.wallTimeMs} ms (CPU ${result.cpuTimeMs} ms) · ${formatMemory(result.peakRssKb)} · ${result.message}"
                    }
                } else {
                    "in: ${item.input.trim().replace('\n', ' ').ifEmpty { "<empty>" }}"
                }
                Text(
                    text = subtitle,
                    color = Color(0xFF9AA3B2),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onRun,
                enabled = !isRunningSuite,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Run Test", tint = Color(0xFF98C379), modifier = Modifier.size(18.dp))
            }
            if (result != null && verdict != JudgeVerdict.RUNNING) {
                IconButton(onClick = onViewDetail, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Difference, contentDescription = "View Output / Diff", tint = Color(0xFF61AFEF), modifier = Modifier.size(16.dp))
                }
            }
            IconButton(
                onClick = onEdit,
                enabled = !isRunningSuite,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(Icons.Default.Edit, contentDescription = "Edit Test", tint = Color(0xFFABB2BF), modifier = Modifier.size(16.dp))
            }
            IconButton(
                onClick = onDelete,
                enabled = !isRunningSuite,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Test", tint = Color(0xFFE06C75), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun TestCaseEditorDialog(
    title: String,
    initialName: String,
    initialInput: String,
    initialExpected: String,
    allowNameEdit: Boolean,
    onSave: (name: String, input: String, expected: String) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var name by remember { mutableStateOf(initialName) }
    var inputText by remember { mutableStateOf(initialInput) }
    var expectedText by remember { mutableStateOf(initialExpected) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (allowNameEdit) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Test Name (optional, e.g. 01, edge_case)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Input (stdin)", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = {
                        clipboard.getText()?.text?.let { inputText = it }
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste")
                    }
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    minLines = 3,
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Expected Output (stdout)", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = {
                        clipboard.getText()?.text?.let { expectedText = it }
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste")
                    }
                }
                OutlinedTextField(
                    value = expectedText,
                    onValueChange = { expectedText = it },
                    minLines = 3,
                    maxLines = 6,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, inputText, expectedText) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun JudgeConfigDialog(
    initial: JudgeConfig,
    onSave: (JudgeConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var timeLimitText by remember { mutableStateOf(initial.timeLimitMs.toString()) }
    var memLimitText by remember { mutableStateOf(initial.memoryLimitMb.toString()) }
    var mode by remember { mutableStateOf(initial.compareMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Judge Configuration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = timeLimitText,
                    onValueChange = { timeLimitText = it.filter(Char::isDigit) },
                    label = { Text("Time Limit (ms)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = memLimitText,
                    onValueChange = { memLimitText = it.filter(Char::isDigit) },
                    label = { Text("Memory Limit (MB, checked via Peak RSS)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Comparison Mode", style = MaterialTheme.typography.labelLarge)
                CompareMode.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { mode = option }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = mode == option, onClick = { mode = option })
                        Column {
                            Text(option.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val tl = timeLimitText.toLongOrNull()?.coerceIn(100L, 60_000L) ?: 2_000L
                val ml = memLimitText.toIntOrNull()?.coerceIn(16, 4096) ?: 256
                onSave(JudgeConfig(timeLimitMs = tl, memoryLimitMb = ml, compareMode = mode))
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TestResultDetailDialog(
    result: TestCaseResult,
    onDismiss: () -> Unit
) {
    val (badgeBg, badgeFg) = verdictColors(result.verdict)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(color = badgeBg, shape = RoundedCornerShape(4.dp)) {
                    Text(
                        text = result.verdict.badge,
                        color = badgeFg,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text("Test #${result.testName} — ${result.verdict.fullLabel}")
            }
        },
        text = {
            SelectableSection {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                Text(
                    text = "Wall: ${result.wallTimeMs} ms | CPU: ${result.cpuTimeMs} ms | Peak RSS: ${formatMemory(result.peakRssKb)} | exit=${result.exitCode}" +
                        if (result.termSignal != 0) " | sig=${result.termSignal}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.message.isNotBlank()) {
                    Text(result.message, style = MaterialTheme.typography.bodySmall)
                }

                if (result.diffLines.isNotEmpty()) {
                    Text("Output Diff (- Expected / + Actual)", style = MaterialTheme.typography.labelLarge)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF12151B))
                            .horizontalScroll(rememberScrollState())
                            .padding(6.dp)
                    ) {
                        result.diffLines.forEach { line ->
                            val (prefix, bg, fg) = when (line.kind) {
                                OutputDiffKind.SAME -> Triple("  ", Color.Transparent, Color(0xFFDCDFE4))
                                OutputDiffKind.EXPECTED -> Triple("- ", Color(0x332EA043), Color(0xFF98C379))
                                OutputDiffKind.ACTUAL -> Triple("+ ", Color(0x33F85149), Color(0xFFE06C75))
                            }
                            Text(
                                text = "${line.lineNumber.toString().padStart(3)} $prefix${line.text}",
                                color = fg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                } else if (result.actualOutput.isNotBlank()) {
                    Text("Actual Output", style = MaterialTheme.typography.labelLarge)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF12151B))
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    ) {
                        Text(
                            text = result.actualOutput,
                            color = Color(0xFFDCDFE4),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp
                        )
                    }
                }

                if (result.stderrOutput.isNotBlank()) {
                    Text("Stderr / Build Log", style = MaterialTheme.typography.labelLarge)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1A1215))
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    ) {
                        Text(
                            text = result.stderrOutput,
                            color = Color(0xFFE06C75),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp
                        )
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

private fun verdictColors(verdict: JudgeVerdict): Pair<Color, Color> = when (verdict) {
    JudgeVerdict.AC -> Color(0x3398C379) to Color(0xFF98C379)
    JudgeVerdict.WA -> Color(0x33E06C75) to Color(0xFFE06C75)
    JudgeVerdict.TLE -> Color(0x33E5C07B) to Color(0xFFE5C07B)
    JudgeVerdict.MLE -> Color(0x33C678DD) to Color(0xFFC678DD)
    JudgeVerdict.RE -> Color(0x44FF5555) to Color(0xFFFF6E6E)
    JudgeVerdict.CE -> Color(0x44E06C75) to Color(0xFFE06C75)
    JudgeVerdict.RUNNING -> Color(0x3361AFEF) to Color(0xFF61AFEF)
    JudgeVerdict.PENDING -> Color(0x227F848E) to Color(0xFFABB2BF)
}

private fun formatMemory(rssKb: Long): String {
    return if (rssKb >= 1024L) {
        String.format(Locale.US, "%.1f MB", rssKb / 1024.0)
    } else {
        "$rssKb KB"
    }
}
