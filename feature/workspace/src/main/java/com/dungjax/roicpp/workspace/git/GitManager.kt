package com.dungjax.roicpp.workspace.git

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.pty.NativePty
import com.dungjax.roicpp.toolchain.ToolchainPaths
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class GitCommandResult(
    val success: Boolean,
    val stdout: String,
    val stderr: String,
    val exitCode: Int
) {
    val combinedOutput: String
        get() = listOf(stdout.trim(), stderr.trim()).filter { it.isNotEmpty() }.joinToString("\n")
}

@Singleton
class GitManager @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    val credentialStore: GitCredentialStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    fun isGitInstalled(): Boolean {
        return toolchainPaths.gitBinary.exists() && toolchainPaths.gitBinary.canExecute()
    }

    suspend fun inspectStatus(projectRoot: File): GitStatusSnapshot = withContext(ioDispatcher) {
        if (!isGitInstalled()) {
            return@withContext GitStatusSnapshot(
                isGitRepo = File(projectRoot, ".git").exists(),
                gitAvailable = false,
                errorMessage = "Git CLI is not installed. Install the 'git' package in Package Manager."
            )
        }
        if (!File(projectRoot, ".git").exists()) {
            return@withContext GitStatusSnapshot(isGitRepo = false, gitAvailable = true)
        }
        val res = runGit(projectRoot, listOf("status", "--porcelain=v2", "--branch"))
        if (!res.success) {
            GitStatusSnapshot(
                isGitRepo = true,
                gitAvailable = true,
                errorMessage = res.combinedOutput.ifBlank { "git status failed (exit ${res.exitCode})" }
            )
        } else {
            GitOutputParser.parsePorcelainV2Status(res.stdout)
        }
    }

    suspend fun initRepository(projectRoot: File): GitCommandResult = withContext(ioDispatcher) {
        val creds = credentialStore.loadHttpsCredentials()
        val init = runGit(projectRoot, listOf("init", "-b", "main"))
        if (init.success) {
            runGit(projectRoot, listOf("config", "user.name", creds.authorName))
            runGit(projectRoot, listOf("config", "user.email", creds.authorEmail))
        }
        init
    }

    suspend fun cloneRepository(remoteUrl: String, destinationDir: File): GitCommandResult =
        withContext(ioDispatcher) {
            destinationDir.parentFile?.mkdirs()
            runGit(
                workingDir = destinationDir.parentFile ?: toolchainPaths.projectsDir,
                args = listOf("clone", remoteUrl.trim(), destinationDir.absolutePath),
                withRemoteAuth = true,
                timeoutMs = 120_000L
            )
        }

    suspend fun stageFile(projectRoot: File, relativePath: String): GitCommandResult =
        withContext(ioDispatcher) {
            runGit(projectRoot, listOf("add", "--", relativePath))
        }

    suspend fun unstageFile(projectRoot: File, relativePath: String): GitCommandResult =
        withContext(ioDispatcher) {
            val res = runGit(projectRoot, listOf("restore", "--staged", "--", relativePath))
            if (res.success) res else runGit(projectRoot, listOf("reset", "HEAD", "--", relativePath))
        }

    suspend fun stageAll(projectRoot: File): GitCommandResult = withContext(ioDispatcher) {
        runGit(projectRoot, listOf("add", "-A"))
    }

    suspend fun commit(projectRoot: File, message: String): GitCommandResult = withContext(ioDispatcher) {
        val creds = credentialStore.loadHttpsCredentials()
        runGit(
            projectRoot,
            listOf(
                "-c", "user.name=${creds.authorName}",
                "-c", "user.email=${creds.authorEmail}",
                "commit", "-m", message.trim()
            )
        )
    }

    suspend fun diffFile(projectRoot: File, relativePath: String, staged: Boolean): List<DiffLine> =
        withContext(ioDispatcher) {
            val args = buildList {
                add("diff")
                if (staged) add("--cached")
                add("--")
                add(relativePath)
            }
            val res = runGit(projectRoot, args)
            GitOutputParser.parseUnifiedDiff(res.stdout)
        }

    suspend fun listBranches(projectRoot: File): List<GitBranchEntry> = withContext(ioDispatcher) {
        val res = runGit(projectRoot, listOf("branch", "--format=%(HEAD)\t%(refname:short)"))
        if (!res.success) emptyList() else GitOutputParser.parseBranches(res.stdout)
    }

    suspend fun checkoutBranch(
        projectRoot: File,
        branchName: String,
        createNew: Boolean = false
    ): GitCommandResult = withContext(ioDispatcher) {
        val args = if (createNew) {
            listOf("checkout", "-b", branchName.trim())
        } else {
            listOf("checkout", branchName.trim())
        }
        runGit(projectRoot, args)
    }

    suspend fun recentCommits(projectRoot: File, limit: Int = 25): List<GitCommitEntry> =
        withContext(ioDispatcher) {
            val res = runGit(
                projectRoot,
                listOf("log", "-n", limit.toString(), "--format=%H\u001F%h\u001F%an\u001F%ar\u001F%s")
            )
            if (!res.success) emptyList() else GitOutputParser.parseLog(res.stdout)
        }

    suspend fun pull(projectRoot: File): GitCommandResult = withContext(ioDispatcher) {
        runGit(projectRoot, listOf("pull"), withRemoteAuth = true, timeoutMs = 120_000L)
    }

    suspend fun push(projectRoot: File): GitCommandResult = withContext(ioDispatcher) {
        runGit(projectRoot, listOf("push"), withRemoteAuth = true, timeoutMs = 120_000L)
    }

    suspend fun generateSshKey(comment: String = "roicpp-android"): GitCommandResult =
        withContext(ioDispatcher) {
            val keygen = File(toolchainPaths.binDir, "ssh-keygen")
            if (!keygen.exists() || !keygen.canExecute()) {
                return@withContext GitCommandResult(
                    success = false,
                    stdout = "",
                    stderr = "ssh-keygen is not installed. Install the 'git' package (includes OpenSSH) or import an existing SSH private key.",
                    exitCode = 127
                )
            }
            credentialStore.sshDir.mkdirs()
            credentialStore.sshPrivateKeyFile.delete()
            credentialStore.sshPublicKeyFile.delete()

            val stdoutFile = File(toolchainPaths.tmpDir, "sshgen-out-${System.nanoTime()}.log")
            val stderrFile = File(toolchainPaths.tmpDir, "sshgen-err-${System.nanoTime()}.log")
            try {
                val res = NativePty.runMeasuredProcess(
                    command = keygen.absolutePath,
                    workingDirectory = credentialStore.sshDir,
                    arguments = listOf(
                        keygen.absolutePath,
                        "-t", "ed25519",
                        "-N", "",
                        "-C", comment,
                        "-f", credentialStore.sshPrivateKeyFile.absolutePath
                    ),
                    environment = toolchainPaths.buildEnvironment(),
                    stdoutFile = stdoutFile,
                    stderrFile = stderrFile,
                    timeoutMs = 30_000L
                )
                GitCommandResult(
                    success = res.exitCode == 0,
                    stdout = if (stdoutFile.exists()) stdoutFile.readText() else "",
                    stderr = if (stderrFile.exists()) stderrFile.readText() else "",
                    exitCode = res.exitCode
                )
            } finally {
                stdoutFile.delete()
                stderrFile.delete()
            }
        }

    private fun runGit(
        workingDir: File,
        args: List<String>,
        withRemoteAuth: Boolean = false,
        timeoutMs: Long = 30_000L
    ): GitCommandResult {
        if (!isGitInstalled()) {
            return GitCommandResult(
                success = false,
                stdout = "",
                stderr = "Git binary not found at ${toolchainPaths.gitBinary.absolutePath}",
                exitCode = 127
            )
        }
        toolchainPaths.ensureBaseDirectories()
        val stdoutFile = File(toolchainPaths.tmpDir, "git-out-${System.nanoTime()}.log")
        val stderrFile = File(toolchainPaths.tmpDir, "git-err-${System.nanoTime()}.log")
        val extraEnv = linkedMapOf("GIT_TERMINAL_PROMPT" to "0")
        var askPassScript: File? = null

        if (withRemoteAuth) {
            val creds = credentialStore.loadHttpsCredentials()
            askPassScript = credentialStore.createEphemeralAskPassScript(creds)
            if (askPassScript != null) {
                extraEnv["GIT_ASKPASS"] = askPassScript.absolutePath
            }
            credentialStore.buildSshCommand()?.let { sshCmd ->
                extraEnv["GIT_SSH_COMMAND"] = sshCmd
            }
        }

        return try {
            val metrics = NativePty.runMeasuredProcess(
                command = toolchainPaths.gitBinary.absolutePath,
                workingDirectory = workingDir,
                arguments = listOf(toolchainPaths.gitBinary.absolutePath) + args,
                environment = toolchainPaths.buildEnvironment(extraEnv),
                stdoutFile = stdoutFile,
                stderrFile = stderrFile,
                timeoutMs = timeoutMs
            )
            GitCommandResult(
                success = metrics.exitCode == 0 && !metrics.timedOut && metrics.termSignal == 0,
                stdout = if (stdoutFile.exists()) stdoutFile.readText() else "",
                stderr = if (stderrFile.exists()) stderrFile.readText() else "",
                exitCode = metrics.exitCode
            )
        } finally {
            askPassScript?.delete()
            stdoutFile.delete()
            stderrFile.delete()
        }
    }
}
