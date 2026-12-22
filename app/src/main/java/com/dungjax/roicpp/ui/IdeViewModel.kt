package com.dungjax.roicpp.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dungjax.roicpp.build.BuildEngine
import com.dungjax.roicpp.build.CompilerDiagnostic
import com.dungjax.roicpp.build.DiagnosticSeverity
import com.dungjax.roicpp.core.data.EditorThemeId
import com.dungjax.roicpp.core.data.IdePreferencesRepository
import com.dungjax.roicpp.core.data.IdeSettings
import com.dungjax.roicpp.debugger.BreakpointSpec
import com.dungjax.roicpp.debugger.DebugIoMode
import com.dungjax.roicpp.debugger.DebugSessionState
import com.dungjax.roicpp.debugger.DebugStackFrame
import com.dungjax.roicpp.debugger.DebugVariable
import com.dungjax.roicpp.debugger.LldbDapClient
import com.dungjax.roicpp.editor.EditorBreakpointMarker
import com.dungjax.roicpp.editor.EditorCompletionCandidate
import com.dungjax.roicpp.editor.EditorDiagnosticMarker
import com.dungjax.roicpp.editor.EditorJumpRequest
import com.dungjax.roicpp.lsp.ClangFormatRunner
import com.dungjax.roicpp.lsp.ClangdLspClient
import com.dungjax.roicpp.lsp.LspDiagnostic
import com.dungjax.roicpp.lsp.LspDiagnosticSeverity
import com.dungjax.roicpp.lsp.LspServerState
import com.dungjax.roicpp.service.IdeRuntimeService
import com.dungjax.roicpp.terminal.TerminalSessionManager
import com.dungjax.roicpp.terminal.TerminalSessionState
import com.dungjax.roicpp.terminal.TerminalTabKind
import com.dungjax.roicpp.testrunner.JudgeConfig
import com.dungjax.roicpp.testrunner.JudgeSuiteSummary
import com.dungjax.roicpp.testrunner.TestCaseItem
import com.dungjax.roicpp.testrunner.TestCaseRepository
import com.dungjax.roicpp.testrunner.TestCaseResult
import com.dungjax.roicpp.testrunner.TestJudgeEngine
import com.dungjax.roicpp.GraphicsRunnerActivity
import com.dungjax.roicpp.toolchain.CuratedPackageCatalog
import com.dungjax.roicpp.toolchain.CuratedPackageItem
import com.dungjax.roicpp.toolchain.TermuxPackageEntry
import com.dungjax.roicpp.toolchain.ToolchainInstallState
import com.dungjax.roicpp.toolchain.ToolchainManager
import com.dungjax.roicpp.toolchain.ToolchainPackageSpec
import com.dungjax.roicpp.toolchain.ToolchainStatus
import com.dungjax.roicpp.workspace.BuildTargetParser
import com.dungjax.roicpp.workspace.CppBuildType
import com.dungjax.roicpp.workspace.FileNode
import com.dungjax.roicpp.workspace.ProjectConfigStore
import com.dungjax.roicpp.workspace.ProjectTemplate
import com.dungjax.roicpp.workspace.RoiCppProjectConfig
import com.dungjax.roicpp.workspace.WorkspaceManager
import com.dungjax.roicpp.workspace.git.GitBranchEntry
import com.dungjax.roicpp.workspace.git.GitCommitEntry
import com.dungjax.roicpp.workspace.git.GitDiffDialogState
import com.dungjax.roicpp.workspace.git.GitHttpsCredentials
import com.dungjax.roicpp.workspace.git.GitManager
import com.dungjax.roicpp.workspace.git.GitStatusSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject

enum class SidebarSection(val title: String) {
    EXPLORER("Explorer"),
    GIT("Git"),
    PACKAGES("Packages")
}

enum class BottomDockTab(val title: String) {
    TERMINAL("Terminal"),
    BUILD("Build Output"),
    PROBLEMS("Problems"),
    JUDGE("Judge"),
    DEBUG("Debug")
}

data class OpenEditorTab(
    val file: File,
    val content: String,
    val isDirty: Boolean = false
)

data class IdeUiState(
    val activeSidebar: SidebarSection = SidebarSection.EXPLORER,
    val projectRoot: File? = null,
    val projectConfig: RoiCppProjectConfig = RoiCppProjectConfig(),
    val discoveredTargets: List<String> = listOf("app"),
    val availableProjects: List<File> = emptyList(),
    val fileNodes: List<FileNode> = emptyList(),
    val expandedDirs: Set<String> = emptySet(),
    val openTabs: List<OpenEditorTab> = emptyList(),
    val activeTabPath: String? = null,
    val jumpRequest: EditorJumpRequest? = null,
    val hoverText: String? = null,
    val bottomDockVisible: Boolean = true,
    val activeBottomTab: BottomDockTab = BottomDockTab.TERMINAL,
    val activeTerminalTab: TerminalTabKind = TerminalTabKind.RUN,
    val isBuilding: Boolean = false,
    val buildLog: String = "",
    val diagnostics: List<CompilerDiagnostic> = emptyList(),
    val toolchainStatus: ToolchainStatus = ToolchainStatus(
        hasClangpp = false,
        hasCmake = false,
        hasNinja = false,
        hasMake = false,
        hasGit = false,
        hasClangd = false,
        hasLldbDap = false,
        prefixPath = ""
    ),
    val manifestPackages: List<ToolchainPackageSpec> = emptyList(),
    val packageCatalog: List<CuratedPackageItem> = CuratedPackageCatalog.defaultEntries,
    val manifestError: String? = null,
    val gitStatus: GitStatusSnapshot = GitStatusSnapshot(),
    val gitBranches: List<GitBranchEntry> = emptyList(),
    val gitCommits: List<GitCommitEntry> = emptyList(),
    val gitLastOutput: String? = null,
    val activeGitDiff: GitDiffDialogState? = null,
    val savedGitCreds: GitHttpsCredentials = GitHttpsCredentials(),
    val sshPublicKey: String? = null,
    val testCases: List<TestCaseItem> = emptyList(),
    val judgeConfig: JudgeConfig = JudgeConfig(),
    val judgeResults: Map<String, TestCaseResult> = emptyMap(),
    val judgeSummary: JudgeSuiteSummary? = null,
    val isJudging: Boolean = false,
    val activeTestResultDetail: TestCaseResult? = null,
    val breakpointsByFile: Map<String, List<BreakpointSpec>> = emptyMap(),
    val debugIoMode: DebugIoMode = DebugIoMode.InteractivePty,
    val statusMessage: String = "Ready"
) {
    val activeTab: OpenEditorTab?
        get() = openTabs.firstOrNull { it.file.absolutePath == activeTabPath }
}

@HiltViewModel
class IdeViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val workspaceManager: WorkspaceManager,
    private val toolchainManager: ToolchainManager,
    private val buildEngine: BuildEngine,
    private val terminalManager: TerminalSessionManager,
    private val gitManager: GitManager,
    private val lspClient: ClangdLspClient,
    private val clangFormatRunner: ClangFormatRunner,
    private val testCaseRepository: TestCaseRepository,
    private val testJudgeEngine: TestJudgeEngine,
    private val dapClient: LldbDapClient,
    private val preferences: IdePreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    val settings: StateFlow<IdeSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), IdeSettings())

    val installedPackageIds: StateFlow<Set<String>> = toolchainManager.installedPackagesFlow
        .map { list -> list.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val terminalSessions: StateFlow<Map<TerminalTabKind, TerminalSessionState>> =
        terminalManager.sessions

    val toolchainInstallState: StateFlow<ToolchainInstallState> =
        toolchainManager.installState

    val termuxIndex: StateFlow<Map<String, TermuxPackageEntry>> =
        toolchainManager.termuxIndex

    val lspServerState: StateFlow<LspServerState> = lspClient.serverState

    val lspDiagnosticsByFile: StateFlow<Map<String, List<LspDiagnostic>>> =
        lspClient.diagnosticsByFile

    val debugSessionState: StateFlow<DebugSessionState> = dapClient.sessionState

    private var lspDidChangeJob: Job? = null

    init {
        attachDebuggerCallbacks()
        initializeWorkspace()
    }

    private fun attachDebuggerCallbacks() {
        dapClient.attachHostCallbacks(
            onRunInTerminal = { req ->
                terminalManager.startCustomCommandInRunTab(
                    commandArgs = req.commandArgs,
                    workingDir = req.workingDir,
                    extraEnv = req.env
                )
            },
            onOutput = { _, text ->
                terminalManager.appendExternalOutput(TerminalTabKind.RUN, text)
            },
            onBreakpointVerified = { filePath, line, verified ->
                _uiState.update { state ->
                    val list = state.breakpointsByFile[filePath].orEmpty()
                    val updated = list.map { bp ->
                        if (bp.line == line) bp.copy(verified = verified) else bp
                    }
                    state.copy(breakpointsByFile = state.breakpointsByFile + (filePath to updated))
                }
            }
        )
        viewModelScope.launch {
            var lastJumpKey: String? = null
            dapClient.sessionState.collect { dbg ->
                val path = dbg.activeFilePath
                val line = dbg.activeLine
                if (path != null && line != null) {
                    val key = "$path:$line:${dbg.activeFrameId}"
                    if (key != lastJumpKey) {
                        lastJumpKey = key
                        val targetFile = File(path)
                        if (targetFile.exists()) {
                            openFile(targetFile, jumpLine = line, jumpColumn = 1)
                        }
                    }
                } else {
                    lastJumpKey = null
                }
            }
        }
    }

    private fun initializeWorkspace() {
        viewModelScope.launch {
            val initialSettings = preferences.settingsFlow.first()
            lspClient.setEnabled(initialSettings.lspEnabled)

            val status = toolchainManager.inspectStatus()
            val projectsRoot = toolchainManager.paths.projectsDir
            val defaultProject = workspaceManager.ensureDefaultProject(projectsRoot)
            val projects = workspaceManager.listProjects(projectsRoot)
            val creds = gitManager.credentialStore.loadHttpsCredentials()
            val sshPub = gitManager.credentialStore.readSshPublicKey()
            _uiState.update {
                it.copy(
                    toolchainStatus = status,
                    availableProjects = projects,
                    savedGitCreds = creds,
                    sshPublicKey = sshPub
                )
            }
            openProject(defaultProject)
        }
    }

    fun onAppBackgrounded() {
        lspClient.onAppBackgrounded()
    }

    fun onAppForegrounded() {
        lspClient.onAppForegrounded()
    }

    fun toggleLspEnabled() {
        val next = !settings.value.lspEnabled
        updateLspEnabled(next)
    }

    fun updateLspEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.updateLspEnabled(enabled)
            lspClient.setEnabled(enabled)
            _uiState.update {
                it.copy(statusMessage = if (enabled) "clangd LSP enabled" else "clangd LSP disabled (low-RAM mode)")
            }
        }
    }

    fun updateClangFormatStyle(style: String) {
        viewModelScope.launch {
            preferences.updateClangFormatStyle(style)
        }
    }

    fun selectSidebar(section: SidebarSection) {
        _uiState.update { it.copy(activeSidebar = section) }
        if (section == SidebarSection.GIT) {
            refreshGit()
        }
    }

    fun openProject(projectDir: File) {
        viewModelScope.launch {
            val config = ProjectConfigStore.load(projectDir)
            val targets = BuildTargetParser.discoverTargets(projectDir)
            val nodes = workspaceManager.flattenTree(projectDir, emptySet())
            val entryFile = File(projectDir, "main.cpp").takeIf { it.exists() }
                ?: File(projectDir, "src/main.cpp").takeIf { it.exists() }
                ?: nodes.firstOrNull { !it.isDirectory }?.file

            val tabs = if (entryFile != null) {
                listOf(OpenEditorTab(entryFile, workspaceManager.readText(entryFile)))
            } else {
                emptyList()
            }

            preferences.updateLastOpenedProject(projectDir.absolutePath)
            _uiState.update {
                it.copy(
                    projectRoot = projectDir,
                    projectConfig = config,
                    discoveredTargets = targets,
                    fileNodes = nodes,
                    expandedDirs = emptySet(),
                    openTabs = tabs,
                    activeTabPath = entryFile?.absolutePath,
                    diagnostics = emptyList(),
                    buildLog = "",
                    hoverText = null,
                    activeGitDiff = null,
                    judgeResults = emptyMap(),
                    judgeSummary = null,
                    activeTestResultDetail = null,
                    statusMessage = "Opened ${projectDir.name}"
                )
            }

            startLspForProject(projectDir, config)
            if (entryFile != null && tabs.isNotEmpty()) {
                lspClient.didOpen(entryFile, tabs.first().content)
            }
            refreshTestCases()
            refreshGit()
        }
    }

    private fun startLspForProject(projectDir: File, config: RoiCppProjectConfig) {
        viewModelScope.launch {
            val buildDir = ProjectConfigStore.resolveBuildDir(
                projectRoot = projectDir,
                config = config,
                internalProjectsRoot = toolchainManager.paths.projectsDir,
                buildsCacheDir = toolchainManager.paths.buildsCacheDir
            )
            lspClient.startForWorkspace(projectDir, buildDir)
        }
    }

    fun saveProjectConfig(config: RoiCppProjectConfig) {
        val projectRoot = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            ProjectConfigStore.save(projectRoot, config)
            val targets = BuildTargetParser.discoverTargets(projectRoot)
            _uiState.update {
                it.copy(
                    projectConfig = config,
                    discoveredTargets = targets,
                    statusMessage = "Saved roicpp.json (target: ${config.activeTarget})"
                )
            }
            refreshTestCases()
            refreshFileTree()
        }
    }

    fun createNewProject(name: String, template: ProjectTemplate) {
        viewModelScope.launch {
            val root = toolchainManager.paths.projectsDir
            val projectDir = workspaceManager.createProjectFromTemplate(root, name, template)
            val projects = workspaceManager.listProjects(root)
            _uiState.update { it.copy(availableProjects = projects) }
            openProject(projectDir)
        }
    }

    fun exportProjectToZip(destUri: Uri) {
        val projectRoot = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            saveDirtyTabsSuspend()
            runCatching {
                appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                    workspaceManager.exportProjectZip(projectRoot, out)
                } ?: throw IllegalStateException("Unable to open destination file")
            }.onSuccess { count ->
                _uiState.update { it.copy(statusMessage = "Exported $count files to ZIP") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Export failed: ${err.message}") }
            }
        }
    }

    fun importProjectFromZip(sourceUri: Uri, displayName: String) {
        viewModelScope.launch {
            val projectsRoot = toolchainManager.paths.projectsDir
            val projectName = displayName.substringBeforeLast('.').ifBlank { "imported-cpp" }
            runCatching {
                appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                    workspaceManager.importProjectZip(projectsRoot, projectName, input)
                } ?: throw IllegalStateException("Unable to open ZIP archive")
            }.onSuccess { importedDir ->
                val projects = workspaceManager.listProjects(projectsRoot)
                _uiState.update { it.copy(availableProjects = projects) }
                openProject(importedDir)
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "ZIP import failed: ${err.message}") }
            }
        }
    }

    fun refreshFileTree() {
        val projectRoot = _uiState.value.projectRoot ?: return
        val expanded = _uiState.value.expandedDirs
        viewModelScope.launch {
            val nodes = workspaceManager.flattenTree(projectRoot, expanded)
            val targets = BuildTargetParser.discoverTargets(projectRoot)
            _uiState.update { it.copy(fileNodes = nodes, discoveredTargets = targets) }
        }
    }

    fun toggleDirectory(dir: File) {
        val current = _uiState.value.expandedDirs
        val next = if (dir.absolutePath in current) {
            current - dir.absolutePath
        } else {
            current + dir.absolutePath
        }
        _uiState.update { it.copy(expandedDirs = next) }
        refreshFileTree()
    }

    fun openFile(file: File, jumpLine: Int? = null, jumpColumn: Int? = null) {
        viewModelScope.launch {
            val existing = _uiState.value.openTabs.firstOrNull { it.file.absolutePath == file.absolutePath }
            val updatedTabs = if (existing != null) {
                _uiState.value.openTabs
            } else {
                val content = workspaceManager.readText(file)
                lspClient.didOpen(file, content)
                _uiState.value.openTabs + OpenEditorTab(file = file, content = content)
            }
            val jump = if (jumpLine != null) {
                EditorJumpRequest(file.absolutePath, jumpLine, jumpColumn ?: 1)
            } else {
                null
            }
            _uiState.update {
                it.copy(
                    openTabs = updatedTabs,
                    activeTabPath = file.absolutePath,
                    jumpRequest = jump,
                    hoverText = null
                )
            }
        }
    }

    fun closeTab(filePath: String) {
        lspClient.didClose(File(filePath))
        _uiState.update { state ->
            val remaining = state.openTabs.filterNot { it.file.absolutePath == filePath }
            val nextActive = if (state.activeTabPath == filePath) {
                remaining.lastOrNull()?.file?.absolutePath
            } else {
                state.activeTabPath
            }
            state.copy(openTabs = remaining, activeTabPath = nextActive, hoverText = null)
        }
    }

    fun onEditorContentChanged(filePath: String, newText: String) {
        _uiState.update { state ->
            val updated = state.openTabs.map { tab ->
                if (tab.file.absolutePath == filePath) {
                    tab.copy(content = newText, isDirty = true)
                } else {
                    tab
                }
            }
            state.copy(openTabs = updated)
        }

        // Debounced LSP didChange sync (300ms) for smooth 60fps typing
        lspDidChangeJob?.cancel()
        lspDidChangeJob = viewModelScope.launch {
            delay(300L)
            lspClient.didChange(File(filePath), newText)
        }
    }

    fun fetchLspCompletionsBlocking(
        file: File,
        line0Based: Int,
        col0Based: Int
    ): List<EditorCompletionCandidate> {
        if (lspClient.serverState.value != LspServerState.Ready) return emptyList()
        return runCatching {
            runBlocking {
                withTimeoutOrNull(1_500L) {
                    lspClient.requestCompletion(file, line0Based, col0Based)
                }.orEmpty().map { item ->
                    EditorCompletionCandidate(
                        label = item.label,
                        detail = item.detail,
                        insertText = item.insertText,
                        lspKind = item.kind
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun requestHoverAt(line0Based: Int, col0Based: Int) {
        val activeFile = _uiState.value.activeTab?.file ?: return
        viewModelScope.launch {
            if (lspClient.serverState.value != LspServerState.Ready) {
                _uiState.update { it.copy(statusMessage = "Hover unavailable: clangd is not ready") }
                return@launch
            }
            val hover = lspClient.requestHover(activeFile, line0Based, col0Based)
            if (hover != null) {
                _uiState.update { it.copy(hoverText = hover.contents) }
            } else {
                _uiState.update { it.copy(statusMessage = "No hover information at cursor") }
            }
        }
    }

    fun dismissHover() {
        _uiState.update { it.copy(hoverText = null) }
    }

    fun requestGoToDefinitionAt(line0Based: Int, col0Based: Int) {
        val activeFile = _uiState.value.activeTab?.file ?: return
        viewModelScope.launch {
            if (lspClient.serverState.value != LspServerState.Ready) {
                _uiState.update { it.copy(statusMessage = "Go-to-Definition unavailable: clangd is not ready") }
                return@launch
            }
            val location = lspClient.requestDefinition(activeFile, line0Based, col0Based)
            if (location != null) {
                val targetFile = File(location.filePath)
                if (targetFile.exists()) {
                    openFile(targetFile, jumpLine = location.line, jumpColumn = location.column)
                    _uiState.update {
                        it.copy(statusMessage = "Jumped to ${targetFile.name}:${location.line}")
                    }
                }
            } else {
                _uiState.update { it.copy(statusMessage = "No definition found at cursor") }
            }
        }
    }

    fun formatActiveFile(onApplyFormattedText: (String) -> Unit) {
        val projectRoot = _uiState.value.projectRoot ?: return
        val activeTab = _uiState.value.activeTab ?: return
        viewModelScope.launch {
            val result = clangFormatRunner.formatCode(
                projectRoot = projectRoot,
                sourceFile = activeTab.file,
                code = activeTab.content,
                fallbackStyle = settings.value.clangFormatStyle
            )
            val formatted = result.formattedCode
            if (result.success && formatted != null) {
                onApplyFormattedText(formatted)
                onEditorContentChanged(activeTab.file.absolutePath, formatted)
                _uiState.update { it.copy(statusMessage = result.message) }
            } else {
                _uiState.update { it.copy(statusMessage = result.message) }
            }
        }
    }

    fun saveAllOpenTabs() {
        viewModelScope.launch {
            saveDirtyTabsSuspend()
            val root = _uiState.value.projectRoot
            if (root != null) {
                val targets = BuildTargetParser.discoverTargets(root)
                _uiState.update { it.copy(discoveredTargets = targets, statusMessage = "Saved all files") }
            }
        }
    }

    private suspend fun saveDirtyTabsSuspend() {
        val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty }
        for (tab in dirtyTabs) {
            workspaceManager.writeText(tab.file, tab.content)
            lspClient.didSave(tab.file)
        }
        if (dirtyTabs.isNotEmpty()) {
            _uiState.update { state ->
                state.copy(openTabs = state.openTabs.map { it.copy(isDirty = false) })
            }
        }
    }

    fun createFileInProject(fileName: String) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            val created = workspaceManager.createFile(root, fileName)
            refreshFileTree()
            openFile(created)
        }
    }

    fun createFolderInProject(folderName: String) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            workspaceManager.createDirectory(root, folderName)
            refreshFileTree()
        }
    }

    fun deleteEntry(file: File) {
        viewModelScope.launch {
            workspaceManager.deleteEntry(file)
            closeTab(file.absolutePath)
            refreshFileTree()
        }
    }

    fun buildAndRun(runAfterBuild: Boolean) {
        val projectRoot = _uiState.value.projectRoot ?: return
        if (_uiState.value.isBuilding) return

        viewModelScope.launch {
            saveDirtyTabsSuspend()
            IdeRuntimeService.start(appContext, "Building ${projectRoot.name}...")
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    bottomDockVisible = true,
                    activeBottomTab = BottomDockTab.BUILD,
                    statusMessage = "Building ${projectRoot.name}..."
                )
            }

            val config = ProjectConfigStore.load(projectRoot)
            val result = buildEngine.build(
                projectRoot = projectRoot,
                activeSourceFile = _uiState.value.activeTab?.file,
                config = config
            )

            _uiState.update {
                it.copy(
                    isBuilding = false,
                    buildLog = result.buildLog,
                    diagnostics = result.diagnostics,
                    activeBottomTab = when {
                        result.success && runAfterBuild -> BottomDockTab.TERMINAL
                        !result.success && result.diagnostics.isNotEmpty() -> BottomDockTab.PROBLEMS
                        else -> BottomDockTab.BUILD
                    },
                    activeTerminalTab = if (result.success && runAfterBuild) {
                        TerminalTabKind.RUN
                    } else {
                        it.activeTerminalTab
                    },
                    statusMessage = if (result.success) {
                        "Build succeeded (${result.durationMs} ms)"
                    } else {
                        "Build failed (${result.diagnostics.size} diagnostics)"
                    }
                )
            }

            // Refresh clangd compile_commands.json after successful CMake/SingleFile build
            if (result.success && settings.value.lspEnabled && lspClient.isClangdInstalled() &&
                lspClient.serverState.value != LspServerState.Ready
            ) {
                startLspForProject(projectRoot, config)
            }

            val outputBinary = result.outputBinary
            if (result.success && runAfterBuild && outputBinary != null) {
                val activeText = _uiState.value.activeTab?.content.orEmpty()
                val isGfxApp = activeText.contains("roicpp/gfx.hpp") ||
                    runCatching {
                        File(projectRoot, "main.cpp").takeIf { it.isFile }?.readText()?.contains("roicpp/gfx.hpp") == true
                    }.getOrDefault(false)

                if (isGfxApp) {
                    val intent = GraphicsRunnerActivity.createIntent(
                        context = appContext,
                        binaryPath = outputBinary.absolutePath,
                        workingDir = projectRoot.absolutePath,
                        prefixDir = toolchainManager.paths.prefixDir.absolutePath,
                        title = projectRoot.name
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    appContext.startActivity(intent)
                } else {
                    terminalManager.runBinary(
                        binary = outputBinary,
                        workingDir = projectRoot,
                        args = config.runArgs,
                        extraEnv = config.env
                    )
                }
            }
        }
    }

    fun jumpToDiagnostic(diagnostic: CompilerDiagnostic) {
        val file = File(diagnostic.filePath)
        if (file.exists() && file.isFile) {
            openFile(file, jumpLine = diagnostic.line, jumpColumn = diagnostic.column)
        }
    }

    // --- Git Operations ---

    fun refreshGit() {
        val projectRoot = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            val status = gitManager.inspectStatus(projectRoot)
            val branches = if (status.isGitRepo && status.gitAvailable) {
                gitManager.listBranches(projectRoot)
            } else emptyList()
            val commits = if (status.isGitRepo && status.gitAvailable) {
                gitManager.recentCommits(projectRoot)
            } else emptyList()

            _uiState.update {
                it.copy(
                    gitStatus = status,
                    gitBranches = branches,
                    gitCommits = commits
                )
            }
        }
    }

    fun gitInit() {
        val projectRoot = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            val res = gitManager.initRepository(projectRoot)
            _uiState.update {
                it.copy(
                    gitLastOutput = res.combinedOutput.ifBlank { "Initialized empty Git repository" },
                    statusMessage = if (res.success) "Git initialized" else "Git init failed"
                )
            }
            refreshGit()
        }
    }

    fun gitClone(remoteUrl: String, folderName: String) {
        viewModelScope.launch {
            val projectsRoot = toolchainManager.paths.projectsDir
            val destDir = File(projectsRoot, folderName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
            _uiState.update { it.copy(statusMessage = "Cloning $folderName...") }
            val res = gitManager.cloneRepository(remoteUrl, destDir)
            if (res.success) {
                val projects = workspaceManager.listProjects(projectsRoot)
                _uiState.update {
                    it.copy(
                        availableProjects = projects,
                        gitLastOutput = "Cloned $folderName",
                        statusMessage = "Cloned $folderName"
                    )
                }
                openProject(destDir)
            } else {
                _uiState.update {
                    it.copy(
                        gitLastOutput = res.combinedOutput,
                        statusMessage = "Git clone failed"
                    )
                }
            }
        }
    }

    fun gitStageFile(path: String) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            gitManager.stageFile(root, path)
            refreshGit()
        }
    }

    fun gitUnstageFile(path: String) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            gitManager.unstageFile(root, path)
            refreshGit()
        }
    }

    fun gitStageAll() {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            gitManager.stageAll(root)
            refreshGit()
        }
    }

    fun gitCommit(message: String) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            saveDirtyTabsSuspend()
            val res = gitManager.commit(root, message)
            _uiState.update {
                it.copy(
                    gitLastOutput = res.combinedOutput,
                    statusMessage = if (res.success) "Committed changes" else "Commit failed"
                )
            }
            refreshGit()
        }
    }

    fun gitViewDiff(path: String, staged: Boolean) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            val lines = gitManager.diffFile(root, path, staged)
            _uiState.update {
                it.copy(activeGitDiff = GitDiffDialogState(path, staged, lines))
            }
        }
    }

    fun gitDismissDiff() {
        _uiState.update { it.copy(activeGitDiff = null) }
    }

    fun gitCheckoutBranch(branchName: String, createNew: Boolean) {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            val res = gitManager.checkoutBranch(root, branchName, createNew)
            _uiState.update {
                it.copy(
                    gitLastOutput = res.combinedOutput,
                    statusMessage = if (res.success) "Switched to $branchName" else "Checkout failed"
                )
            }
            refreshFileTree()
            refreshGit()
        }
    }

    fun gitPull() {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Pulling from remote...") }
            val res = gitManager.pull(root)
            _uiState.update {
                it.copy(
                    gitLastOutput = res.combinedOutput,
                    statusMessage = if (res.success) "Git pull succeeded" else "Git pull failed"
                )
            }
            refreshFileTree()
            refreshGit()
        }
    }

    fun gitPush() {
        val root = _uiState.value.projectRoot ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Pushing to remote...") }
            val res = gitManager.push(root)
            _uiState.update {
                it.copy(
                    gitLastOutput = res.combinedOutput,
                    statusMessage = if (res.success) "Git push succeeded" else "Git push failed"
                )
            }
            refreshGit()
        }
    }

    fun saveGitCredentials(creds: GitHttpsCredentials) {
        viewModelScope.launch {
            gitManager.credentialStore.saveHttpsCredentials(creds)
            _uiState.update {
                it.copy(
                    savedGitCreds = creds,
                    statusMessage = "Saved encrypted Git credentials"
                )
            }
        }
    }

    fun generateSshKey() {
        viewModelScope.launch {
            val res = gitManager.generateSshKey()
            val pub = gitManager.credentialStore.readSshPublicKey()
            _uiState.update {
                it.copy(
                    sshPublicKey = pub,
                    gitLastOutput = res.combinedOutput.ifBlank { "Generated Ed25519 SSH key" },
                    statusMessage = if (res.success) "Generated SSH key" else "SSH key generation failed"
                )
            }
        }
    }

    fun importSshKey(privateKeyPem: String, publicKey: String) {
        viewModelScope.launch {
            gitManager.credentialStore.importSshPrivateKey(privateKeyPem, publicKey)
            val pub = gitManager.credentialStore.readSshPublicKey()
            _uiState.update {
                it.copy(
                    sshPublicKey = pub,
                    statusMessage = "Imported SSH private key"
                )
            }
        }
    }

    // --- Test Case Manager & Judge ---

    fun refreshTestCases() {
        val root = _uiState.value.projectRoot ?: return
        val target = _uiState.value.projectConfig.activeTarget.ifBlank { "app" }
        viewModelScope.launch {
            val config = testCaseRepository.loadConfig(root, target)
            val cases = testCaseRepository.loadCases(root, target)
            _uiState.update {
                it.copy(testCases = cases, judgeConfig = config)
            }
        }
    }

    fun addTestCase(name: String?, input: String, expectedOutput: String) {
        val root = _uiState.value.projectRoot ?: return
        val target = _uiState.value.projectConfig.activeTarget.ifBlank { "app" }
        viewModelScope.launch {
            val created = testCaseRepository.addCase(root, target, name, input, expectedOutput)
            refreshTestCases()
            refreshFileTree()
            _uiState.update { it.copy(statusMessage = "Added test case #${created.name}") }
        }
    }

    fun updateTestCase(item: TestCaseItem, input: String, expectedOutput: String) {
        viewModelScope.launch {
            testCaseRepository.updateCase(item, input, expectedOutput)
            refreshTestCases()
            _uiState.update { state ->
                state.copy(
                    judgeResults = state.judgeResults - item.id,
                    statusMessage = "Updated test case #${item.name}"
                )
            }
        }
    }

    fun deleteTestCase(item: TestCaseItem) {
        viewModelScope.launch {
            testCaseRepository.deleteCase(item)
            refreshTestCases()
            refreshFileTree()
            _uiState.update { state ->
                state.copy(
                    judgeResults = state.judgeResults - item.id,
                    statusMessage = "Deleted test case #${item.name}"
                )
            }
        }
    }

    fun saveJudgeConfig(config: JudgeConfig) {
        val root = _uiState.value.projectRoot ?: return
        val target = _uiState.value.projectConfig.activeTarget.ifBlank { "app" }
        viewModelScope.launch {
            testCaseRepository.saveConfig(root, target, config)
            _uiState.update {
                it.copy(
                    judgeConfig = config,
                    statusMessage = "Saved judge config (${config.timeLimitMs}ms / ${config.memoryLimitMb}MB)"
                )
            }
        }
    }

    fun runAllTests() {
        runTestCases(_uiState.value.testCases)
    }

    fun runSingleTest(item: TestCaseItem) {
        runTestCases(listOf(item))
    }

    private fun runTestCases(casesToRun: List<TestCaseItem>) {
        val root = _uiState.value.projectRoot ?: return
        if (_uiState.value.isJudging || casesToRun.isEmpty()) return

        viewModelScope.launch {
            saveDirtyTabsSuspend()
            IdeRuntimeService.start(appContext, "Running ${casesToRun.size} test(s)...")
            _uiState.update {
                it.copy(
                    isJudging = true,
                    bottomDockVisible = true,
                    activeBottomTab = BottomDockTab.JUDGE,
                    statusMessage = "Judging ${casesToRun.size} test(s)..."
                )
            }

            val projectConfig = ProjectConfigStore.load(root)
            val outcome = testJudgeEngine.runSuite(
                projectRoot = root,
                activeSourceFile = _uiState.value.activeTab?.file,
                config = projectConfig,
                cases = casesToRun,
                judgeConfig = _uiState.value.judgeConfig
            ) { testId, partialResult ->
                _uiState.update { state ->
                    state.copy(judgeResults = state.judgeResults + (testId to partialResult))
                }
            }

            val mergedResults = _uiState.value.judgeResults + outcome.results
            val allCases = _uiState.value.testCases
            val aggregateSummary = if (casesToRun.size == allCases.size) {
                outcome.summary
            } else {
                val passedTotal = allCases.count { mergedResults[it.id]?.verdict == com.dungjax.roicpp.testrunner.JudgeVerdict.AC }
                val maxWall = mergedResults.values.maxOfOrNull { it.wallTimeMs } ?: 0L
                val maxCpu = mergedResults.values.maxOfOrNull { it.cpuTimeMs } ?: 0L
                val maxRss = mergedResults.values.maxOfOrNull { it.peakRssKb } ?: 0L
                JudgeSuiteSummary(
                    total = allCases.size,
                    passed = passedTotal,
                    maxWallTimeMs = maxWall,
                    maxCpuTimeMs = maxCpu,
                    peakRssKb = maxRss,
                    compileErrorLog = outcome.summary.compileErrorLog
                )
            }

            _uiState.update {
                it.copy(
                    isJudging = false,
                    judgeResults = mergedResults,
                    judgeSummary = aggregateSummary,
                    statusMessage = if (outcome.summary.compileErrorLog != null) {
                        "Judge failed: Compilation Error"
                    } else {
                        "Judge done: ${outcome.summary.passed}/${outcome.summary.total} AC (max ${outcome.summary.maxWallTimeMs} ms)"
                    }
                )
            }
        }
    }

    fun showTestResultDetail(result: TestCaseResult) {
        _uiState.update { it.copy(activeTestResultDetail = result) }
    }

    fun dismissTestResultDetail() {
        _uiState.update { it.copy(activeTestResultDetail = null) }
    }

    // --- Visual Debugger (lldb-dap) ---

    fun startDebugging() {
        val root = _uiState.value.projectRoot ?: return
        if (_uiState.value.isBuilding) return

        viewModelScope.launch {
            saveDirtyTabsSuspend()
            IdeRuntimeService.start(appContext, "Debugging ${root.name}...")
            _uiState.update {
                it.copy(
                    isBuilding = true,
                    bottomDockVisible = true,
                    activeBottomTab = BottomDockTab.DEBUG,
                    statusMessage = "Building Debug target (-g -O0)..."
                )
            }

            // Always force Debug symbols (-g -O0) for lldb-dap sessions
            val debugConfig = ProjectConfigStore.load(root).copy(buildType = CppBuildType.Debug)
            val buildResult = buildEngine.build(
                projectRoot = root,
                activeSourceFile = _uiState.value.activeTab?.file,
                config = debugConfig
            )

            val outputBinary = buildResult.outputBinary
            if (!buildResult.success || outputBinary == null) {
                _uiState.update {
                    it.copy(
                        isBuilding = false,
                        buildLog = buildResult.buildLog,
                        diagnostics = buildResult.diagnostics,
                        activeBottomTab = if (buildResult.diagnostics.isNotEmpty()) BottomDockTab.PROBLEMS else BottomDockTab.BUILD,
                        statusMessage = "Debug build failed"
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isBuilding = false,
                    buildLog = buildResult.buildLog,
                    diagnostics = buildResult.diagnostics,
                    activeBottomTab = BottomDockTab.DEBUG,
                    statusMessage = "Starting lldb-dap..."
                )
            }

            val watchExprs = dapClient.sessionState.value.watchEntries.map { it.expression }
            val started = dapClient.startDebugSession(
                programBinary = outputBinary,
                workingDir = root,
                programArgs = debugConfig.runArgs,
                extraEnv = debugConfig.env,
                breakpoints = _uiState.value.breakpointsByFile,
                watchExpressions = watchExprs,
                ioMode = _uiState.value.debugIoMode
            )
            _uiState.update {
                it.copy(statusMessage = if (started) "Debugger active" else (dapClient.sessionState.value.errorMessage ?: "Debugger failed"))
            }
        }
    }

    fun debugContinue() = dapClient.continueExecution()
    fun debugPause() = dapClient.pauseExecution()
    fun debugStepOver() = dapClient.stepOver()
    fun debugStepIn() = dapClient.stepIn()
    fun debugStepOut() = dapClient.stepOut()
    fun debugStop() {
        dapClient.stopSession()
        _uiState.update { it.copy(statusMessage = "Debugger stopped") }
    }

    fun debugSelectFrame(frame: DebugStackFrame) = dapClient.selectStackFrame(frame)
    fun debugToggleVariable(variable: DebugVariable) = dapClient.toggleVariableExpanded(variable)
    fun debugAddWatch(expr: String) = dapClient.addWatchExpression(expr)
    fun debugRemoveWatch(expr: String) = dapClient.removeWatchExpression(expr)
    fun debugEvaluateConsole(expr: String) = dapClient.evaluateInConsole(expr)

    fun selectDebugIoMode(mode: DebugIoMode) {
        _uiState.update { it.copy(debugIoMode = mode) }
    }

    fun toggleBreakpoint(file: File, line1Based: Int) {
        val path = file.absolutePath
        val existingList = _uiState.value.breakpointsByFile[path].orEmpty()
        val existing = existingList.firstOrNull { it.line == line1Based }
        val updatedList = if (existing != null) {
            existingList.filterNot { it.line == line1Based }
        } else {
            (existingList + BreakpointSpec(filePath = path, line = line1Based)).sortedBy { it.line }
        }
        updateBreakpointsForFile(path, updatedList)
    }

    fun toggleBreakpointEnabled(bp: BreakpointSpec) {
        val list = _uiState.value.breakpointsByFile[bp.filePath].orEmpty()
        val updated = list.map {
            if (it.line == bp.line) it.copy(enabled = !it.enabled) else it
        }
        updateBreakpointsForFile(bp.filePath, updated)
    }

    fun updateBreakpointCondition(bp: BreakpointSpec, condition: String) {
        val list = _uiState.value.breakpointsByFile[bp.filePath].orEmpty()
        val updated = list.map {
            if (it.line == bp.line) it.copy(condition = condition.trim()) else it
        }
        updateBreakpointsForFile(bp.filePath, updated)
    }

    fun deleteBreakpoint(bp: BreakpointSpec) {
        val list = _uiState.value.breakpointsByFile[bp.filePath].orEmpty()
        updateBreakpointsForFile(bp.filePath, list.filterNot { it.line == bp.line })
    }

    private fun updateBreakpointsForFile(filePath: String, updated: List<BreakpointSpec>) {
        _uiState.update { state ->
            val map = if (updated.isEmpty()) {
                state.breakpointsByFile - filePath
            } else {
                state.breakpointsByFile + (filePath to updated)
            }
            state.copy(breakpointsByFile = map)
        }
        viewModelScope.launch {
            dapClient.syncBreakpoints(filePath, updated)
        }
    }

    // --- Terminal & Bottom Dock ---

    fun toggleBottomDock() {
        _uiState.update { it.copy(bottomDockVisible = !it.bottomDockVisible) }
    }

    fun selectBottomTab(tab: BottomDockTab) {
        _uiState.update { it.copy(bottomDockVisible = true, activeBottomTab = tab) }
    }

    fun selectTerminalTab(tab: TerminalTabKind) {
        _uiState.update { it.copy(activeTerminalTab = tab) }
    }

    fun startInteractiveShell() {
        val cwd = _uiState.value.projectRoot ?: toolchainManager.paths.homeDir
        IdeRuntimeService.start(appContext, "Interactive shell active")
        terminalManager.startInteractiveShell(cwd)
    }

    fun sendTerminalInput(tab: TerminalTabKind, text: String) {
        terminalManager.sendInput(tab, text)
    }

    fun sendTerminalInterrupt(tab: TerminalTabKind) {
        terminalManager.sendInterrupt(tab)
    }

    fun killTerminal(tab: TerminalTabKind) {
        terminalManager.killSession(tab)
    }

    fun clearTerminal(tab: TerminalTabKind) {
        terminalManager.clearOutput(tab)
    }

    // --- Toolchain & Curated Packages ---

    fun refreshToolchainManifest() {
        viewModelScope.launch {
            val url = settings.value.manifestUrl
            _uiState.update { it.copy(manifestError = null) }
            toolchainManager.fetchManifest(url)
                .onSuccess { manifest ->
                    _uiState.update {
                        it.copy(
                            manifestPackages = manifest.packages,
                            packageCatalog = CuratedPackageCatalog.mergeWithRemoteManifest(manifest.packages),
                            manifestError = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            manifestError = "Manifest unavailable (${err.message}). You can import an offline .tar.zst/.tar.xz package."
                        )
                    }
                }
        }
    }

    fun installToolchainPackage(spec: ToolchainPackageSpec) {
        viewModelScope.launch {
            IdeRuntimeService.start(appContext, "Installing ${spec.name}...")
            toolchainManager.installPackage(spec)
                .onSuccess { status ->
                    _uiState.update {
                        it.copy(
                            toolchainStatus = status,
                            statusMessage = "Installed ${spec.name}"
                        )
                    }
                    refreshGit()
                    val root = _uiState.value.projectRoot
                    if (root != null && status.hasClangd && settings.value.lspEnabled) {
                        startLspForProject(root, _uiState.value.projectConfig)
                    }
                }
        }
    }

    fun refreshTermuxIndex(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Loading Termux ARM64 package index...") }
            toolchainManager.refreshTermuxIndex(forceRefresh)
                .onSuccess { count ->
                    _uiState.update { it.copy(statusMessage = "Loaded $count Termux ARM64 packages") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Termux index error: ${err.message}") }
                }
        }
    }

    fun installTermuxPackage(packageName: String) {
        viewModelScope.launch {
            IdeRuntimeService.start(appContext, "Installing $packageName...")
            toolchainManager.installTermuxPackage(packageName)
                .onSuccess { status ->
                    _uiState.update {
                        it.copy(
                            toolchainStatus = status,
                            statusMessage = "Installed $packageName"
                        )
                    }
                }
        }
    }

    fun installLibraryFromUrl(rawUrl: String) {
        viewModelScope.launch {
            IdeRuntimeService.start(appContext, "Downloading library...")
            toolchainManager.installFromUrlOrGitHub(rawUrl)
                .onSuccess { res ->
                    _uiState.update {
                        it.copy(
                            toolchainStatus = toolchainManager.inspectStatus(),
                            statusMessage = "Extracted ${res.libraryName} (${res.kind.name})"
                        )
                    }
                }
        }
    }

    fun runShellCommand(command: String) {
        val cwd = _uiState.value.projectRoot ?: toolchainManager.paths.homeDir
        _uiState.update {
            it.copy(
                bottomDockVisible = true,
                activeBottomTab = BottomDockTab.TERMINAL,
                activeTerminalTab = TerminalTabKind.SHELL
            )
        }
        IdeRuntimeService.start(appContext, "Running command in Shell...")
        terminalManager.startInteractiveShell(cwd)
        terminalManager.sendInput(TerminalTabKind.SHELL, command + "\n")
    }

    fun importOfflineToolchainArchive(uri: Uri, displayName: String) {
        viewModelScope.launch {
            IdeRuntimeService.start(appContext, "Importing offline toolchain...")
            toolchainManager.installOfflineArchive(uri, displayName)
                .onSuccess { status ->
                    _uiState.update {
                        it.copy(
                            toolchainStatus = status,
                            statusMessage = "Toolchain imported successfully"
                        )
                    }
                    refreshGit()
                    val root = _uiState.value.projectRoot
                    if (root != null && status.hasClangd && settings.value.lspEnabled) {
                        startLspForProject(root, _uiState.value.projectConfig)
                    }
                }
        }
    }

    fun updateEditorTheme(theme: EditorThemeId) {
        viewModelScope.launch { preferences.updateEditorTheme(theme) }
    }

    fun updateFontSize(sizeSp: Float) {
        viewModelScope.launch { preferences.updateFontSize(sizeSp) }
    }

    fun updateWordWrap(enabled: Boolean) {
        viewModelScope.launch { preferences.updateWordWrap(enabled) }
    }
}

fun LspDiagnostic.toEditorMarker(): EditorDiagnosticMarker = EditorDiagnosticMarker(
    startLine0 = range.start.line,
    startCol0 = range.start.character,
    endLine0 = range.end.line,
    endCol0 = range.end.character,
    isError = severity == LspDiagnosticSeverity.ERROR,
    message = message
)

fun LspDiagnostic.toCompilerDiagnostic(): CompilerDiagnostic = CompilerDiagnostic(
    filePath = filePath,
    line = range.start.line + 1,
    column = range.start.character + 1,
    severity = when (severity) {
        LspDiagnosticSeverity.ERROR -> DiagnosticSeverity.ERROR
        LspDiagnosticSeverity.WARNING -> DiagnosticSeverity.WARNING
        else -> DiagnosticSeverity.NOTE
    },
    message = "[clangd] $message"
)

fun BreakpointSpec.toEditorMarker(): EditorBreakpointMarker = EditorBreakpointMarker(
    line1Based = line,
    isConditional = isConditional,
    enabled = enabled
)
