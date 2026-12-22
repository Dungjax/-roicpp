package com.dungjax.roicpp.workspace

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
fun ProjectConfigDialog(
    initialConfig: RoiCppProjectConfig,
    discoveredTargets: List<String>,
    onSave: (RoiCppProjectConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var buildSystem by remember(initialConfig) { mutableStateOf(initialConfig.buildSystem) }
    var cppStandard by remember(initialConfig) { mutableStateOf(initialConfig.cppStandard) }
    var buildType by remember(initialConfig) { mutableStateOf(initialConfig.buildType) }
    var activeTarget by remember(initialConfig) { mutableStateOf(initialConfig.activeTarget) }
    var compilerFlagsText by remember(initialConfig) {
        mutableStateOf(initialConfig.compilerFlags.joinToString(" "))
    }
    var cmakeArgsText by remember(initialConfig) {
        mutableStateOf(initialConfig.cmakeArgs.joinToString(" "))
    }
    var runArgsText by remember(initialConfig) {
        mutableStateOf(initialConfig.runArgs.joinToString(" "))
    }
    var envText by remember(initialConfig) {
        mutableStateOf(initialConfig.env.entries.joinToString("\n") { "${it.key}=${it.value}" })
    }
    var externalBuildDir by remember(initialConfig) { mutableStateOf(initialConfig.externalBuildDir) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Project Configuration (roicpp.json)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Build System", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BuildSystemKind.entries.forEach { kind ->
                        FilterChip(
                            selected = buildSystem == kind,
                            onClick = { buildSystem = kind },
                            label = { Text(kind.name) }
                        )
                    }
                }

                Text("C++ Standard", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("c++17", "c++20", "c++23").forEach { std ->
                        FilterChip(
                            selected = cppStandard == std,
                            onClick = { cppStandard = std },
                            label = { Text(std.uppercase()) }
                        )
                    }
                }

                Text("Build Type", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CppBuildType.entries.forEach { type ->
                        FilterChip(
                            selected = buildType == type,
                            onClick = { buildType = type },
                            label = { Text(type.name) }
                        )
                    }
                }

                OutlinedTextField(
                    value = activeTarget,
                    onValueChange = { activeTarget = it },
                    label = { Text("Active Executable Target") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                if (discoveredTargets.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        discoveredTargets.forEach { target ->
                            FilterChip(
                                selected = activeTarget == target,
                                onClick = { activeTarget = target },
                                label = { Text(target, fontFamily = FontFamily.Monospace) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = compilerFlagsText,
                    onValueChange = { compilerFlagsText = it },
                    label = { Text("Compiler Flags (space-separated)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = cmakeArgsText,
                    onValueChange = { cmakeArgsText = it },
                    label = { Text("Extra CMake Args (e.g., -DBUILD_TESTS=ON)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = runArgsText,
                    onValueChange = { runArgsText = it },
                    label = { Text("Program Run Arguments") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = envText,
                    onValueChange = { envText = it },
                    label = { Text("Environment Variables (KEY=VALUE per line)") },
                    minLines = 2,
                    maxLines = 4,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("External Build Cache Dir", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Keep build/ in app-internal cache (required for /sdcard sources)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = externalBuildDir,
                        onCheckedChange = { externalBuildDir = it }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsedEnv = envText.lineSequence()
                        .map { it.trim() }
                        .filter { it.contains("=") }
                        .associate {
                            val idx = it.indexOf('=')
                            it.substring(0, idx).trim() to it.substring(idx + 1).trim()
                        }
                        .filterKeys { it.isNotBlank() }

                    onSave(
                        initialConfig.copy(
                            buildSystem = buildSystem,
                            cppStandard = cppStandard,
                            buildType = buildType,
                            activeTarget = activeTarget.trim().ifBlank { "app" },
                            compilerFlags = compilerFlagsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() },
                            cmakeArgs = cmakeArgsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() },
                            runArgs = runArgsText.trim().split(Regex("\\s+")).filter { it.isNotBlank() },
                            env = parsedEnv,
                            externalBuildDir = externalBuildDir
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
