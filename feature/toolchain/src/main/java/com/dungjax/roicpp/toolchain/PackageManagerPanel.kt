package com.dungjax.roicpp.toolchain

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dungjax.roicpp.core.ui.CopyIconButton
import com.dungjax.roicpp.core.ui.SelectableSection

private enum class PackageFilter(val label: String) {
    POPULAR("Popular"),
    TERMUX_ALL("All (3000+)"),
    URL_GITHUB("URL / GitHub")
}

@Composable
fun PackageManagerPanel(
    catalog: List<CuratedPackageItem>,
    termuxIndex: Map<String, TermuxPackageEntry>,
    installedIds: Set<String>,
    installState: ToolchainInstallState,
    onRefreshManifest: () -> Unit,
    onRefreshTermuxIndex: () -> Unit,
    onInstallPackage: (ToolchainPackageSpec) -> Unit,
    onInstallTermuxPackage: (String) -> Unit,
    onInstallFromUrl: (String) -> Unit,
    onRunShellCommand: (String) -> Unit,
    onImportOfflineArchive: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(PackageFilter.POPULAR) }

    val isBusy = installState is ToolchainInstallState.Downloading ||
        installState is ToolchainInstallState.Verifying ||
        installState is ToolchainInstallState.Extracting

    LaunchedEffect(filter) {
        if (filter == PackageFilter.TERMUX_ALL && termuxIndex.isEmpty()) {
            onRefreshTermuxIndex()
        }
    }

    val filteredPopular = remember(catalog, query) {
        val q = query.trim()
        catalog.filter { item ->
            q.isEmpty() ||
                item.spec.name.contains(q, ignoreCase = true) ||
                item.spec.id.contains(q, ignoreCase = true) ||
                item.spec.description.contains(q, ignoreCase = true) ||
                (item.termuxPackage?.contains(q, ignoreCase = true) == true)
        }
    }

    val filteredTermux = remember(termuxIndex, query) {
        TermuxAptRepository.search(termuxIndex, query, limit = 80)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SelectableSection {
                Text(
                    text = "ARM64 PACKAGES",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row {
                IconButton(
                    onClick = onImportOfflineArchive,
                    enabled = !isBusy,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Import Archive", modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        if (filter == PackageFilter.TERMUX_ALL) onRefreshTermuxIndex()
                        else onRefreshManifest()
                    },
                    enabled = !isBusy,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Catalog", modifier = Modifier.size(18.dp))
                }
            }
        }
        HorizontalDivider()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PackageFilter.entries.forEach { tab ->
                    FilterChip(
                        selected = filter == tab,
                        onClick = { filter = tab },
                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            if (filter != PackageFilter.URL_GITHUB) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = if (filter == PackageFilter.TERMUX_ALL) {
                                "Search 3000+ Termux ARM64 packages..."
                            } else {
                                "Search fmt, json, boost, gtest, curl..."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val statusLine = when (installState) {
                    is ToolchainInstallState.Downloading -> "Downloading ${installState.packageName}..."
                    is ToolchainInstallState.Verifying -> "Verifying SHA-256: ${installState.packageName}..."
                    is ToolchainInstallState.Extracting -> "Extracting ${installState.packageName} (${installState.entriesExtracted})..."
                    else -> ""
                }
                if (statusLine.isNotEmpty()) {
                    SelectableSection {
                        Text(
                            text = statusLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (installState is ToolchainInstallState.Completed) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectableSection(modifier = Modifier.weight(1f)) {
                            Text(
                                text = installState.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        CopyIconButton(text = installState.message, contentDescription = "Copy status")
                    }
                    installState.suggestedCommand?.let { cmd ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onRunShellCommand(cmd) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Build in Shell", style = MaterialTheme.typography.labelSmall)
                            }
                            CopyIconButton(text = cmd, contentDescription = "Copy CMake command")
                        }
                    }
                }
            } else if (installState is ToolchainInstallState.Failed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectableSection(modifier = Modifier.weight(1f)) {
                        Text(
                            text = installState.errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    CopyIconButton(text = installState.errorMessage, contentDescription = "Copy error")
                }
            }
        }

        HorizontalDivider()

        when (filter) {
            PackageFilter.POPULAR -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredPopular, key = { it.spec.id }) { item ->
                        val isInstalled = item.spec.id in installedIds ||
                            (item.termuxPackage != null && "termux:${item.termuxPackage}" in installedIds)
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    SelectableSection(modifier = Modifier.weight(1f)) {
                                        Column {
                                            Text(
                                                text = item.spec.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val subtitle = if (item.termuxPackage != null) {
                                                "Termux APT: ${item.termuxPackage}"
                                            } else {
                                                "v${item.spec.version} · ${formatSizeMb(item.spec.sizeBytes)}"
                                            }
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (isInstalled) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = "Installed",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "Installed",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    } else {
                                        TextButton(
                                            onClick = {
                                                val termuxPkg = item.termuxPackage
                                                if (termuxPkg != null) onInstallTermuxPackage(termuxPkg)
                                                else onInstallPackage(item.spec)
                                            },
                                            enabled = !isBusy
                                        ) {
                                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Install")
                                        }
                                    }
                                }

                                if (item.spec.description.isNotBlank()) {
                                    SelectableSection {
                                        Text(
                                            text = item.spec.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (!item.cmakeSnippet.isNullOrBlank()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        SelectableSection(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.cmakeSnippet,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        CopyIconButton(
                                            text = item.cmakeSnippet,
                                            contentDescription = "Copy CMake snippet",
                                            iconSize = 14.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onImportOfflineArchive,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import .deb / .tar.* / .zip")
                        }
                    }
                }
            }

            PackageFilter.TERMUX_ALL -> {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (termuxIndex.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SelectableSection {
                                    Text(
                                        text = "Loading Termux aarch64 package index (3,000+ ARM64 Bionic packages)...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(onClick = onRefreshTermuxIndex, enabled = !isBusy) {
                                    Text("Retry Load Index")
                                }
                            }
                        }
                    } else {
                        item {
                            SelectableSection {
                                Text(
                                    text = "Showing ${filteredTermux.size} of ${termuxIndex.size} packages (auto-installs deps + SHA-256 verified)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        items(filteredTermux, key = { it.name }) { entry ->
                            val isInstalled = "termux:${entry.name}" in installedIds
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
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        SelectableSection(modifier = Modifier.weight(1f)) {
                                            Column {
                                                Text(
                                                    text = entry.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                                Text(
                                                    text = "v${entry.version} · ${formatSizeMb(entry.sizeBytes)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (isInstalled) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = "Installed",
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        } else {
                                            TextButton(
                                                onClick = { onInstallTermuxPackage(entry.name) },
                                                enabled = !isBusy
                                            ) {
                                                Text("Install")
                                            }
                                        }
                                    }
                                    if (entry.description.isNotBlank()) {
                                        SelectableSection {
                                            Text(
                                                text = entry.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PackageFilter.URL_GITHUB -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SelectableSection {
                        Text(
                            text = "Install ANY C++ library from a GitHub repo or direct archive URL (.tar.gz, .tar.xz, .tar.zst, .zip, .deb). Source repos are extracted cleanly to \$PREFIX/local/src/<name> with a one-tap CMake build button.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("GitHub or Archive URL") },
                        placeholder = { Text("https://github.com/owner/repo", style = MaterialTheme.typography.bodySmall) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onInstallFromUrl(urlInput.trim()) },
                        enabled = !isBusy && urlInput.trim().startsWith("http"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download & Extract")
                    }
                    HorizontalDivider()
                    OutlinedButton(
                        onClick = onImportOfflineArchive,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Local .tar.gz / .zip / .deb")
                    }
                    SelectableSection {
                        Text(
                            text = "Tip: For 2D graphics & touch right inside RoiCpp, create a project using the 'Graphics 2D Window' template (#include <roicpp/gfx.hpp>).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String {
    if (bytes <= 0) return "apt"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) "%.1f MB".format(mb) else "${(bytes / 1024).coerceAtLeast(1)} KB"
}
