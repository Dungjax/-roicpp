package com.dungjax.roicpp.workspace.git

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Commit
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dungjax.roicpp.core.ui.CopyIconButton
import com.dungjax.roicpp.core.ui.SelectableSection

data class GitDiffDialogState(
    val filePath: String,
    val staged: Boolean,
    val lines: List<DiffLine>
)

@Composable
fun GitPanel(
    status: GitStatusSnapshot,
    branches: List<GitBranchEntry>,
    commits: List<GitCommitEntry>,
    lastOutput: String?,
    activeDiff: GitDiffDialogState?,
    savedCreds: GitHttpsCredentials,
    sshPublicKey: String?,
    onRefresh: () -> Unit,
    onInitRepo: () -> Unit,
    onCloneRepo: (remoteUrl: String, folderName: String) -> Unit,
    onStageFile: (String) -> Unit,
    onUnstageFile: (String) -> Unit,
    onStageAll: () -> Unit,
    onCommit: (String) -> Unit,
    onViewDiff: (path: String, staged: Boolean) -> Unit,
    onDismissDiff: () -> Unit,
    onCheckoutBranch: (name: String, createNew: Boolean) -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onSaveCredentials: (GitHttpsCredentials) -> Unit,
    onGenerateSshKey: () -> Unit,
    onImportSshKey: (privateKeyPem: String, publicKey: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var commitMessage by remember { mutableStateOf("") }
    var showCloneDialog by remember { mutableStateOf(false) }
    var showBranchDialog by remember { mutableStateOf(false) }
    var showAuthDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SOURCE CONTROL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row {
                IconButton(onClick = { showAuthDialog = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Key, contentDescription = "Git Auth (PAT / SSH)", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Git Status", modifier = Modifier.size(18.dp))
                }
            }
        }
        HorizontalDivider()

        if (!status.gitAvailable) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = status.errorMessage ?: "Git CLI is not installed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        } else if (!status.isGitRepo) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Current workspace is not a Git repository.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onInitRepo, modifier = Modifier.fillMaxWidth()) {
                    Text("Initialize Repository")
                }
                OutlinedButton(
                    onClick = { showCloneDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Clone Remote Repository")
                }
            }
        } else {
            // Branch + Pull/Push toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val abSuffix = buildString {
                    if (status.ahead > 0) append(" ↑${status.ahead}")
                    if (status.behind > 0) append(" ↓${status.behind}")
                }
                AssistChip(
                    onClick = { showBranchDialog = true },
                    label = {
                        Text(
                            text = "${status.branch}$abSuffix",
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                Row {
                    IconButton(onClick = onPull, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Git Pull", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onPush, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Git Push", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Commit box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = { commitMessage = it },
                    placeholder = { Text("Commit message", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            if (commitMessage.isNotBlank()) {
                                onCommit(commitMessage)
                                commitMessage = ""
                            }
                        },
                        enabled = commitMessage.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Commit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Commit")
                    }
                    OutlinedButton(onClick = onStageAll) {
                        Text("Stage All")
                    }
                }
            }

            if (!lastOutput.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectableSection(modifier = Modifier.weight(1f)) {
                        Text(
                            text = lastOutput,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    CopyIconButton(text = lastOutput, contentDescription = "Copy Git output", iconSize = 14.dp)
                }
            }

            HorizontalDivider()

            LazyColumn(modifier = Modifier.weight(1f)) {
                if (status.staged.isNotEmpty()) {
                    item {
                        SectionLabel("STAGED CHANGES (${status.staged.size})")
                    }
                    items(status.staged, key = { "staged-${it.path}" }) { change ->
                        GitChangeRow(
                            path = change.path,
                            badge = change.indexStatus.toString(),
                            badgeColor = Color(0xFF98C379),
                            actionIcon = Icons.Default.Remove,
                            actionDescription = "Unstage",
                            onAction = { onUnstageFile(change.path) },
                            onViewDiff = { onViewDiff(change.path, true) }
                        )
                    }
                }

                if (status.unstaged.isNotEmpty()) {
                    item {
                        SectionLabel("CHANGES (${status.unstaged.size})")
                    }
                    items(status.unstaged, key = { "unstaged-${it.path}" }) { change ->
                        GitChangeRow(
                            path = change.path,
                            badge = change.worktreeStatus.toString(),
                            badgeColor = Color(0xFFE5C07B),
                            actionIcon = Icons.Default.Add,
                            actionDescription = "Stage",
                            onAction = { onStageFile(change.path) },
                            onViewDiff = { onViewDiff(change.path, false) }
                        )
                    }
                }

                if (status.untracked.isNotEmpty()) {
                    item {
                        SectionLabel("UNTRACKED (${status.untracked.size})")
                    }
                    items(status.untracked, key = { "untracked-${it.path}" }) { change ->
                        GitChangeRow(
                            path = change.path,
                            badge = "U",
                            badgeColor = Color(0xFF61AFEF),
                            actionIcon = Icons.Default.Add,
                            actionDescription = "Stage",
                            onAction = { onStageFile(change.path) },
                            onViewDiff = null
                        )
                    }
                }

                if (commits.isNotEmpty()) {
                    item {
                        HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
                        SectionLabel("RECENT COMMITS")
                    }
                    items(commits, key = { it.fullHash }) { commit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = commit.subject,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${commit.shortHash} · ${commit.author} · ${commit.relativeDate}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (activeDiff != null) {
        VisualDiffDialog(diff = activeDiff, onDismiss = onDismissDiff)
    }

    if (showCloneDialog) {
        CloneRepoDialog(
            onClone = { url, name ->
                onCloneRepo(url, name)
                showCloneDialog = false
            },
            onDismiss = { showCloneDialog = false }
        )
    }

    if (showBranchDialog) {
        BranchDialog(
            branches = branches,
            onCheckout = { name, createNew ->
                onCheckoutBranch(name, createNew)
                showBranchDialog = false
            },
            onDismiss = { showBranchDialog = false }
        )
    }

    if (showAuthDialog) {
        GitCredentialsDialog(
            initialCreds = savedCreds,
            sshPublicKey = sshPublicKey,
            onSaveCreds = {
                onSaveCredentials(it)
                showAuthDialog = false
            },
            onGenerateSshKey = onGenerateSshKey,
            onImportSshKey = onImportSshKey,
            onDismiss = { showAuthDialog = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun GitChangeRow(
    path: String,
    badge: String,
    badgeColor: Color,
    actionIcon: androidx.compose.ui.graphics.vector.ImageVector,
    actionDescription: String,
    onAction: () -> Unit,
    onViewDiff: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onViewDiff != null) { onViewDiff?.invoke() }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = badge,
            color = badgeColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(18.dp)
        )
        Text(
            text = path,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onViewDiff != null) {
            IconButton(onClick = onViewDiff, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Difference, contentDescription = "View Diff", modifier = Modifier.size(16.dp))
            }
        }
        IconButton(onClick = onAction, modifier = Modifier.size(28.dp)) {
            Icon(actionIcon, contentDescription = actionDescription, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun VisualDiffDialog(
    diff: GitDiffDialogState,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Diff: ${diff.filePath} (${if (diff.staged) "Staged" else "Working Tree"})",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            SelectableSection {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(Color(0xFF12151B))
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(6.dp)
                ) {
                    if (diff.lines.isEmpty()) {
                        Text(
                            text = "No textual diff available.",
                            color = Color(0xFFABB2BF),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    } else {
                        diff.lines.forEach { line ->
                            val (bg, fg) = when (line.kind) {
                                DiffLineKind.ADDED -> Color(0x332EA043) to Color(0xFF98C379)
                                DiffLineKind.REMOVED -> Color(0x33F85149) to Color(0xFFE06C75)
                                DiffLineKind.HUNK -> Color(0x2261AFEF) to Color(0xFF61AFEF)
                                DiffLineKind.HEADER -> Color.Transparent to Color(0xFFE5C07B)
                                DiffLineKind.CONTEXT -> Color.Transparent to Color(0xFFDCDFE4)
                            }
                            Text(
                                text = line.text,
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
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun CloneRepoDialog(
    onClone: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var url by remember { mutableStateOf("") }
    var folderName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clone Git Repository") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        if (folderName.isBlank()) {
                            folderName = it.trim().substringAfterLast('/').removeSuffix(".git")
                        }
                    },
                    label = { Text("HTTPS or SSH Repository URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Local Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onClone(url.trim(), folderName.trim().ifBlank { "cloned-repo" }) },
                enabled = url.isNotBlank()
            ) {
                Text("Clone")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun BranchDialog(
    branches: List<GitBranchEntry>,
    onCheckout: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var newBranch by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Branches") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                branches.forEach { branch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCheckout(branch.name, false) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (branch.isCurrent) "* ${branch.name}" else "  ${branch.name}",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (branch.isCurrent) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                HorizontalDivider()
                OutlinedTextField(
                    value = newBranch,
                    onValueChange = { newBranch = it },
                    label = { Text("Create & checkout new branch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCheckout(newBranch.trim(), true) },
                enabled = newBranch.isNotBlank()
            ) {
                Text("Create Branch")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun GitCredentialsDialog(
    initialCreds: GitHttpsCredentials,
    sshPublicKey: String?,
    onSaveCreds: (GitHttpsCredentials) -> Unit,
    onGenerateSshKey: () -> Unit,
    onImportSshKey: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var username by remember(initialCreds) { mutableStateOf(initialCreds.username) }
    var token by remember(initialCreds) { mutableStateOf(initialCreds.token) }
    var authorName by remember(initialCreds) { mutableStateOf(initialCreds.authorName) }
    var authorEmail by remember(initialCreds) { mutableStateOf(initialCreds.authorEmail) }
    var importPrivKey by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Git Credentials (Keystore Encrypted)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Author Identity", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = authorName,
                    onValueChange = { authorName = it },
                    label = { Text("user.name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = authorEmail,
                    onValueChange = { authorEmail = it },
                    label = { Text("user.email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text("HTTPS Personal Access Token (AES-256-GCM)", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("GitHub / GitLab Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Personal Access Token (PAT)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text("SSH Key (id_ed25519)", style = MaterialTheme.typography.labelLarge)
                if (!sshPublicKey.isNullOrBlank()) {
                    Text(
                        text = sshPublicKey,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = "No SSH key configured yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onGenerateSshKey, modifier = Modifier.fillMaxWidth()) {
                    Text("Generate New Ed25519 SSH Key")
                }
                OutlinedTextField(
                    value = importPrivKey,
                    onValueChange = { importPrivKey = it },
                    label = { Text("Or paste existing SSH private key (PEM)") },
                    minLines = 2,
                    maxLines = 4,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )
                if (importPrivKey.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            onImportSshKey(importPrivKey, "")
                            importPrivKey = ""
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import SSH Private Key")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSaveCreds(
                        GitHttpsCredentials(
                            username = username.trim(),
                            token = token.trim(),
                            authorName = authorName.trim().ifBlank { "RoiCpp User" },
                            authorEmail = authorEmail.trim().ifBlank { "user@roicpp.local" }
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
