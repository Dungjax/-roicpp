package com.dungjax.roicpp.toolchain

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dungjax.roicpp.core.ui.CopyIconButton
import com.dungjax.roicpp.core.ui.SelectableSection

@Composable
fun ToolchainManagerDialog(
    status: ToolchainStatus,
    installState: ToolchainInstallState,
    availablePackages: List<ToolchainPackageSpec>,
    manifestError: String?,
    onRefreshManifest: () -> Unit,
    onInstallPackage: (ToolchainPackageSpec) -> Unit,
    onImportOfflineArchive: () -> Unit,
    onDismiss: () -> Unit
) {
    val isBusy = installState is ToolchainInstallState.Downloading ||
        installState is ToolchainInstallState.Verifying ||
        installState is ToolchainInstallState.Extracting

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = "Offline Toolchain Manager",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectableSection(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PREFIX: ${status.prefixPath}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    CopyIconButton(text = status.prefixPath, contentDescription = "Copy PREFIX")
                }

                ToolchainToolChecklist(status)

                InstallStateBanner(installState)

                if (manifestError != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectableSection(modifier = Modifier.weight(1f)) {
                            Text(
                                text = manifestError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        CopyIconButton(text = manifestError, contentDescription = "Copy error")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onImportOfflineArchive,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import .tar.zst/.xz")
                    }
                    OutlinedButton(
                        onClick = onRefreshManifest,
                        enabled = !isBusy
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh manifest")
                    }
                }

                if (availablePackages.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "Available ARM64 Packages",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(availablePackages, key = { it.id }) { pkg ->
                            PackageSpecCard(
                                spec = pkg,
                                enabled = !isBusy,
                                onInstall = { onInstallPackage(pkg) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ToolchainToolChecklist(status: ToolchainStatus) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ToolStatusRow("clang++ (Core C++ Compiler)", status.hasClangpp)
            ToolStatusRow("cmake / ninja", status.hasCmake && status.hasNinja)
            ToolStatusRow("make", status.hasMake)
            ToolStatusRow("git", status.hasGit)
            ToolStatusRow("clangd (LSP)", status.hasClangd)
            ToolStatusRow("lldb-dap (Debugger)", status.hasLldbDap)
        }
    }
}

@Composable
private fun ToolStatusRow(label: String, installed: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall)
        Icon(
            imageVector = if (installed) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = if (installed) "Installed" else "Not installed",
            tint = if (installed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InstallStateBanner(state: ToolchainInstallState) {
    when (state) {
        ToolchainInstallState.Idle -> Unit
        is ToolchainInstallState.Downloading -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Downloading ${state.packageName}...",
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.totalBytes > 0) {
                    LinearProgressIndicator(
                        progress = { (state.bytesRead.toFloat() / state.totalBytes).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }

        is ToolchainInstallState.Verifying -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Verifying SHA-256 for ${state.packageName}...",
                    style = MaterialTheme.typography.bodySmall
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        is ToolchainInstallState.Extracting -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Extracting ${state.packageName} (${state.entriesExtracted} files): ${state.currentEntry}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        is ToolchainInstallState.Completed -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectableSection(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                CopyIconButton(text = state.message, contentDescription = "Copy status")
            }
        }

        is ToolchainInstallState.Failed -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SelectableSection(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                CopyIconButton(text = state.errorMessage, contentDescription = "Copy error")
            }
        }
    }
}

@Composable
private fun PackageSpecCard(
    spec: ToolchainPackageSpec,
    enabled: Boolean,
    onInstall: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SelectableSection(modifier = Modifier.weight(1f)) {
                Column {
                    Text(
                        text = spec.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (spec.description.isNotBlank()) {
                        Text(
                            text = spec.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onInstall, enabled = enabled) {
                Icon(Icons.Default.CloudDownload, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Install")
            }
        }
    }
}
