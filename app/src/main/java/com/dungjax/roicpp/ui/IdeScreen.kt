package com.dungjax.roicpp.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dungjax.roicpp.build.CompilerDiagnostic
import com.dungjax.roicpp.build.DiagnosticSeverity
import com.dungjax.roicpp.core.data.EditorThemeId
import com.dungjax.roicpp.core.data.IdeSettings
import com.dungjax.roicpp.core.ui.CopyIconButton
import com.dungjax.roicpp.core.ui.SelectableSection
import com.dungjax.roicpp.debugger.DebuggerPanel
import com.dungjax.roicpp.editor.CppCodeEditor
import com.dungjax.roicpp.editor.CppEditorController
import com.dungjax.roicpp.editor.CppEditorTheme
import com.dungjax.roicpp.editor.SymbolInputBar
import com.dungjax.roicpp.lsp.ClangFormatRunner
import com.dungjax.roicpp.lsp.LspServerState
import com.dungjax.roicpp.terminal.TerminalPanel
import com.dungjax.roicpp.testrunner.JudgeSuiteSummary
import com.dungjax.roicpp.testrunner.TestRunnerPanel
import com.dungjax.roicpp.toolchain.PackageManagerPanel
import com.dungjax.roicpp.toolchain.ToolchainManagerDialog
import com.dungjax.roicpp.workspace.FileExplorerPanel
import com.dungjax.roicpp.workspace.ProjectConfigDialog
import com.dungjax.roicpp.workspace.ProjectTemplate
import com.dungjax.roicpp.workspace.git.GitPanel
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdeScreen(
    widthSizeClass: WindowWidthSizeClass,
    viewModel: IdeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val installedPackageIds by viewModel.installedPackageIds.collectAsStateWithLifecycle()
    val terminalSessions by viewModel.terminalSessions.collectAsStateWithLifecycle()
    val installState by viewModel.toolchainInstallState.collectAsStateWithLifecycle()
    val termuxIndex by viewModel.termuxIndex.collectAsStateWithLifecycle()
    val lspServerState by viewModel.lspServerState.collectAsStateWithLifecycle()
    val lspDiagnosticsByFile by viewModel.lspDiagnosticsByFile.collectAsStateWithLifecycle()
    val debugState by viewModel.debugSessionState.collectAsStateWithLifecycle()

    // Resize the IDE above the on-screen keyboard and prioritize the terminal dock while typing.
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val isTypingInTerminal = isImeVisible &&
        uiState.bottomDockVisible &&
        uiState.activeBottomTab == BottomDockTab.TERMINAL

    val mergedProblems = remember(uiState.diagnostics, lspDiagnosticsByFile) {
        val lspList = lspDiagnosticsByFile.values.flatten().map { it.toCompilerDiagnostic() }
        lspList + uiState.diagnostics
    }

    val isExpandedLayout = widthSizeClass != WindowWidthSizeClass.Compact
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val editorController = remember { CppEditorController() }

    var showToolchainDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showProjectConfigDialog by remember { mutableStateOf(false) }
    var showProjectSwitcherDialog by remember { mutableStateOf(false) }

    val archivePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "toolchain.tar.zst"
            viewModel.importOfflineToolchainArchive(uri, name)
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportProjectToZip(uri)
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported-project.zip"
            viewModel.importProjectFromZip(uri, name)
        }
    }

    val sidebarContent: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxSize()) {
            // VS Code-style Activity Rail (Explorer / Git / Packages)
            Column(
                modifier = Modifier
                    .width(46.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActivityRailButton(
                    selected = uiState.activeSidebar == SidebarSection.EXPLORER,
                    icon = Icons.Default.Folder,
                    description = "Explorer",
                    onClick = { viewModel.selectSidebar(SidebarSection.EXPLORER) }
                )
                ActivityRailButton(
                    selected = uiState.activeSidebar == SidebarSection.GIT,
                    icon = Icons.Default.AccountTree,
                    description = "Source Control (Git)",
                    onClick = { viewModel.selectSidebar(SidebarSection.GIT) }
                )
                ActivityRailButton(
                    selected = uiState.activeSidebar == SidebarSection.PACKAGES,
                    icon = Icons.Default.Extension,
                    description = "ARM64 Packages",
                    onClick = { viewModel.selectSidebar(SidebarSection.PACKAGES) }
                )
            }
            VerticalDivider()
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (uiState.activeSidebar) {
                    SidebarSection.EXPLORER -> {
                        FileExplorerPanel(
                            projectName = uiState.projectRoot?.name ?: "No Project",
                            nodes = uiState.fileNodes,
                            expandedDirs = uiState.expandedDirs,
                            selectedFilePath = uiState.activeTabPath,
                            onToggleDir = viewModel::toggleDirectory,
                            onOpenFile = { file ->
                                viewModel.openFile(file)
                                if (!isExpandedLayout) {
                                    coroutineScope.launch { drawerState.close() }
                                }
                            },
                            onCreateFile = viewModel::createFileInProject,
                            onCreateFolder = viewModel::createFolderInProject,
                            onDeleteFile = viewModel::deleteEntry,
                            onNewProject = { showNewProjectDialog = true },
                            onRefresh = viewModel::refreshFileTree
                        )
                    }

                    SidebarSection.GIT -> {
                        GitPanel(
                            status = uiState.gitStatus,
                            branches = uiState.gitBranches,
                            commits = uiState.gitCommits,
                            lastOutput = uiState.gitLastOutput,
                            activeDiff = uiState.activeGitDiff,
                            savedCreds = uiState.savedGitCreds,
                            sshPublicKey = uiState.sshPublicKey,
                            onRefresh = viewModel::refreshGit,
                            onInitRepo = viewModel::gitInit,
                            onCloneRepo = viewModel::gitClone,
                            onStageFile = viewModel::gitStageFile,
                            onUnstageFile = viewModel::gitUnstageFile,
                            onStageAll = viewModel::gitStageAll,
                            onCommit = viewModel::gitCommit,
                            onViewDiff = viewModel::gitViewDiff,
                            onDismissDiff = viewModel::gitDismissDiff,
                            onCheckoutBranch = viewModel::gitCheckoutBranch,
                            onPull = viewModel::gitPull,
                            onPush = viewModel::gitPush,
                            onSaveCredentials = viewModel::saveGitCredentials,
                            onGenerateSshKey = viewModel::generateSshKey,
                            onImportSshKey = viewModel::importSshKey
                        )
                    }

                    SidebarSection.PACKAGES -> {
                        PackageManagerPanel(
                            catalog = uiState.packageCatalog,
                            termuxIndex = termuxIndex,
                            installedIds = installedPackageIds,
                            installState = installState,
                            onRefreshManifest = viewModel::refreshToolchainManifest,
                            onRefreshTermuxIndex = { viewModel.refreshTermuxIndex(true) },
                            onInstallPackage = viewModel::installToolchainPackage,
                            onInstallTermuxPackage = viewModel::installTermuxPackage,
                            onInstallFromUrl = viewModel::installLibraryFromUrl,
                            onRunShellCommand = viewModel::runShellCommand,
                            onImportOfflineArchive = { archivePicker.launch(arrayOf("*/*")) }
                        )
                    }
                }
            }
        }
    }

    val mainScaffold: @Composable () -> Unit = {
        Scaffold(
            modifier = Modifier.imePadding(),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        if (!isExpandedLayout) {
                            IconButton(
                                onClick = { coroutineScope.launch { drawerState.open() } }
                            ) {
                                Icon(Icons.Default.Menu, contentDescription = "Open Sidebar")
                            }
                        }
                    },
                    title = {
                        SelectableSection {
                            Column(
                                modifier = Modifier.clickable { showProjectSwitcherDialog = true }
                            ) {
                                Text(
                                    text = "${uiState.projectRoot?.name ?: "RoiCpp"} [${uiState.projectConfig.activeTarget}]",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = uiState.statusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::saveAllOpenTabs) {
                            Icon(Icons.Default.Save, contentDescription = "Save All")
                        }
                        IconButton(onClick = { showProjectConfigDialog = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Project Config (roicpp.json)")
                        }
                        IconButton(
                            onClick = { viewModel.buildAndRun(runAfterBuild = false) },
                            enabled = !uiState.isBuilding
                        ) {
                            Icon(Icons.Default.Build, contentDescription = "Build")
                        }
                        IconButton(
                            onClick = { viewModel.buildAndRun(runAfterBuild = true) },
                            enabled = !uiState.isBuilding
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Build and Run",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        IconButton(
                            onClick = viewModel::startDebugging,
                            enabled = !uiState.isBuilding
                        ) {
                            Icon(
                                Icons.Default.BugReport,
                                contentDescription = "Debug (lldb-dap)",
                                tint = Color(0xFFE5C07B)
                            )
                        }
                        IconButton(onClick = viewModel::toggleBottomDock) {
                            Icon(Icons.Default.Terminal, contentDescription = "Toggle Bottom Panel")
                        }
                        IconButton(
                            onClick = {
                                showToolchainDialog = true
                                viewModel.refreshToolchainManifest()
                            }
                        ) {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "Toolchain Manager",
                                tint = if (uiState.toolchainStatus.isCoreReady) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                if (uiState.isBuilding) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                Row(modifier = Modifier.weight(1f)) {
                    if (isExpandedLayout) {
                        Surface(
                            modifier = Modifier
                                .width(310.dp)
                                .fillMaxHeight(),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            sidebarContent()
                        }
                        VerticalDivider()
                    }

                    // Main Editor + SymbolBar + Resizable Bottom Dock
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        EditorTabStrip(
                            tabs = uiState.openTabs,
                            activePath = uiState.activeTabPath,
                            onSelect = { viewModel.openFile(it.file) },
                            onClose = { viewModel.closeTab(it.file.absolutePath) }
                        )

                        Box(
                            modifier = Modifier
                                .weight(
                                    when {
                                        !uiState.bottomDockVisible -> 1f
                                        isTypingInTerminal -> 0.22f
                                        else -> 0.58f
                                    }
                                )
                                .fillMaxWidth()
                        ) {
                            val activeTab = uiState.activeTab
                            if (activeTab != null) {
                                val activeMarkers = remember(activeTab.file.absolutePath, lspDiagnosticsByFile) {
                                    lspDiagnosticsByFile[activeTab.file.absolutePath]
                                        .orEmpty()
                                        .map { it.toEditorMarker() }
                                }
                                val activeBreakpoints = remember(activeTab.file.absolutePath, uiState.breakpointsByFile) {
                                    uiState.breakpointsByFile[activeTab.file.absolutePath]
                                        .orEmpty()
                                        .map { it.toEditorMarker() }
                                }
                                val activeDebugLine = if (debugState.activeFilePath == activeTab.file.absolutePath) {
                                    debugState.activeLine
                                } else null
                                CppCodeEditor(
                                    file = activeTab.file,
                                    content = activeTab.content,
                                    theme = settings.editorTheme.toCppEditorTheme(),
                                    fontSizeSp = settings.fontSizeSp,
                                    wordWrap = settings.wordWrap,
                                    diagnostics = activeMarkers,
                                    breakpoints = activeBreakpoints,
                                    debugActiveLine1Based = activeDebugLine,
                                    jumpRequest = uiState.jumpRequest,
                                    controller = editorController,
                                    lspCompletionProvider = viewModel::fetchLspCompletionsBlocking,
                                    onToggleBreakpoint = viewModel::toggleBreakpoint,
                                    onContentChanged = { updated ->
                                        viewModel.onEditorContentChanged(activeTab.file.absolutePath, updated)
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SelectableSection {
                                        Text(
                                            text = "Open or create a C++ file from Explorer",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            uiState.hoverText?.let { hoverDocs ->
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    tonalElevation = 6.dp,
                                    shape = MaterialTheme.shapes.medium
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        SelectableSection(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = hoverDocs,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                        CopyIconButton(
                                            text = hoverDocs,
                                            contentDescription = "Copy Hover Info",
                                            iconSize = 16.dp
                                        )
                                        IconButton(
                                            onClick = viewModel::dismissHover,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Dismiss Hover",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        SymbolInputBar(
                            onInsertSymbol = { editorController.insertText(it) },
                            onUndo = { editorController.undo() },
                            onRedo = { editorController.redo() },
                            onFormatCode = {
                                viewModel.formatActiveFile { formatted ->
                                    editorController.replaceFullText(formatted)
                                }
                            },
                            onHoverInfo = {
                                val pos = editorController.currentCursor()
                                viewModel.requestHoverAt(pos.line0Based, pos.col0Based)
                            },
                            onGoToDefinition = {
                                val pos = editorController.currentCursor()
                                viewModel.requestGoToDefinitionAt(pos.line0Based, pos.col0Based)
                            },
                            onToggleBreakpoint = {
                                val activeFile = uiState.activeTab?.file ?: return@SymbolInputBar
                                val line1 = editorController.currentCursor().line0Based + 1
                                viewModel.toggleBreakpoint(activeFile, line1)
                            }
                        )

                        if (uiState.bottomDockVisible) {
                            HorizontalDivider()
                            Column(
                                modifier = Modifier
                                    .weight(if (isTypingInTerminal) 0.78f else 0.42f)
                                    .fillMaxWidth()
                            ) {
                                BottomDockHeader(
                                    activeTab = uiState.activeBottomTab,
                                    problemsCount = mergedProblems.size,
                                    judgeSummary = uiState.judgeSummary,
                                    lspState = lspServerState,
                                    onSelectTab = viewModel::selectBottomTab,
                                    onToggleLsp = viewModel::toggleLspEnabled,
                                    onCloseDock = viewModel::toggleBottomDock
                                )
                                HorizontalDivider()

                                when (uiState.activeBottomTab) {
                                    BottomDockTab.TERMINAL -> {
                                        TerminalPanel(
                                            activeTab = uiState.activeTerminalTab,
                                            sessions = terminalSessions,
                                            onSelectTab = viewModel::selectTerminalTab,
                                            onStartShell = viewModel::startInteractiveShell,
                                            onSendInput = viewModel::sendTerminalInput,
                                            onSendInterrupt = viewModel::sendTerminalInterrupt,
                                            onKill = viewModel::killTerminal,
                                            onClear = viewModel::clearTerminal,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    BottomDockTab.BUILD -> {
                                        BuildOutputView(
                                            buildLog = uiState.buildLog,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    BottomDockTab.PROBLEMS -> {
                                        ProblemsListView(
                                            diagnostics = mergedProblems,
                                            onJump = viewModel::jumpToDiagnostic,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    BottomDockTab.JUDGE -> {
                                        TestRunnerPanel(
                                            targetName = uiState.projectConfig.activeTarget.ifBlank { "app" },
                                            cases = uiState.testCases,
                                            judgeConfig = uiState.judgeConfig,
                                            results = uiState.judgeResults,
                                            summary = uiState.judgeSummary,
                                            isRunning = uiState.isJudging,
                                            activeDetail = uiState.activeTestResultDetail,
                                            onRunAll = viewModel::runAllTests,
                                            onRunSingle = viewModel::runSingleTest,
                                            onAddCase = viewModel::addTestCase,
                                            onUpdateCase = viewModel::updateTestCase,
                                            onDeleteCase = viewModel::deleteTestCase,
                                            onSaveConfig = viewModel::saveJudgeConfig,
                                            onShowDetail = viewModel::showTestResultDetail,
                                            onDismissDetail = viewModel::dismissTestResultDetail,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    BottomDockTab.DEBUG -> {
                                        DebuggerPanel(
                                            state = debugState,
                                            breakpointsByFile = uiState.breakpointsByFile,
                                            ioMode = uiState.debugIoMode,
                                            availableTestCases = uiState.testCases,
                                            onStartDebug = viewModel::startDebugging,
                                            onContinue = viewModel::debugContinue,
                                            onPause = viewModel::debugPause,
                                            onStepOver = viewModel::debugStepOver,
                                            onStepIn = viewModel::debugStepIn,
                                            onStepOut = viewModel::debugStepOut,
                                            onStop = viewModel::debugStop,
                                            onSelectIoMode = viewModel::selectDebugIoMode,
                                            onSelectFrame = viewModel::debugSelectFrame,
                                            onToggleVariable = viewModel::debugToggleVariable,
                                            onAddWatch = viewModel::debugAddWatch,
                                            onRemoveWatch = viewModel::debugRemoveWatch,
                                            onToggleBreakpointEnabled = viewModel::toggleBreakpointEnabled,
                                            onEditBreakpointCondition = viewModel::updateBreakpointCondition,
                                            onDeleteBreakpoint = viewModel::deleteBreakpoint,
                                            onJumpToLocation = { filePath, line ->
                                                viewModel.openFile(File(filePath), jumpLine = line, jumpColumn = 1)
                                            },
                                            onEvaluateConsole = viewModel::debugEvaluateConsole,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isExpandedLayout) {
        mainScaffold()
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(modifier = Modifier.width(325.dp)) {
                    sidebarContent()
                }
            },
            content = mainScaffold
        )
    }

    if (showToolchainDialog) {
        ToolchainManagerDialog(
            status = uiState.toolchainStatus,
            installState = installState,
            availablePackages = uiState.manifestPackages,
            manifestError = uiState.manifestError,
            onRefreshManifest = viewModel::refreshToolchainManifest,
            onInstallPackage = viewModel::installToolchainPackage,
            onImportOfflineArchive = { archivePicker.launch(arrayOf("*/*")) },
            onDismiss = { showToolchainDialog = false }
        )
    }

    if (showProjectConfigDialog) {
        ProjectConfigDialog(
            initialConfig = uiState.projectConfig,
            discoveredTargets = uiState.discoveredTargets,
            onSave = {
                viewModel.saveProjectConfig(it)
                showProjectConfigDialog = false
            },
            onDismiss = { showProjectConfigDialog = false }
        )
    }

    if (showProjectSwitcherDialog) {
        ProjectSwitcherDialog(
            currentProject = uiState.projectRoot,
            projects = uiState.availableProjects,
            onSelectProject = {
                viewModel.openProject(it)
                showProjectSwitcherDialog = false
            },
            onNewProject = {
                showProjectSwitcherDialog = false
                showNewProjectDialog = true
            },
            onExportZip = {
                showProjectSwitcherDialog = false
                val fileName = "${uiState.projectRoot?.name ?: "roicpp-project"}.zip"
                exportZipLauncher.launch(fileName)
            },
            onImportZip = {
                showProjectSwitcherDialog = false
                importZipLauncher.launch(arrayOf("application/zip", "*/*"))
            },
            onDismiss = { showProjectSwitcherDialog = false }
        )
    }

    if (showSettingsDialog) {
        IdeSettingsDialog(
            settings = settings,
            onSelectTheme = viewModel::updateEditorTheme,
            onFontSizeChange = viewModel::updateFontSize,
            onWordWrapChange = viewModel::updateWordWrap,
            onLspEnabledChange = viewModel::updateLspEnabled,
            onClangFormatStyleChange = viewModel::updateClangFormatStyle,
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            onCreate = { name, template ->
                viewModel.createNewProject(name, template)
                showNewProjectDialog = false
            },
            onDismiss = { showNewProjectDialog = false }
        )
    }
}

@Composable
private fun ActivityRailButton(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
        shape = MaterialTheme.shapes.small
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ProjectSwitcherDialog(
    currentProject: File?,
    projects: List<File>,
    onSelectProject: (File) -> Unit,
    onNewProject: () -> Unit,
    onExportZip: () -> Unit,
    onImportZip: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Projects & Archives") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                projects.forEach { dir ->
                    val isCurrent = dir.absolutePath == currentProject?.absolutePath
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectProject(dir) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = dir.name,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExportZip, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export ZIP")
                    }
                    OutlinedButton(onClick = onImportZip, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import ZIP")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onNewProject) { Text("New Project") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun EditorTabStrip(
    tabs: List<OpenEditorTab>,
    activePath: String?,
    onSelect: (OpenEditorTab) -> Unit,
    onClose: (OpenEditorTab) -> Unit
) {
    if (tabs.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEach { tab ->
                val selected = tab.file.absolutePath == activePath
                Surface(
                    color = if (selected) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        Color.Transparent
                    },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.clickable { onSelect(tab) }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dirtyDot = if (tab.isDirty) " •" else ""
                        Text(
                            text = "${tab.file.name}$dirtyDot",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = { onClose(tab) },
                            modifier = Modifier.size(20.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close ${tab.file.name}",
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun BottomDockHeader(
    activeTab: BottomDockTab,
    problemsCount: Int,
    judgeSummary: JudgeSuiteSummary?,
    lspState: LspServerState,
    onSelectTab: (BottomDockTab) -> Unit,
    onToggleLsp: () -> Unit,
    onCloseDock: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomDockTab.entries.forEach { tab ->
                val label = when {
                    tab == BottomDockTab.PROBLEMS && problemsCount > 0 -> "${tab.title} ($problemsCount)"
                    tab == BottomDockTab.JUDGE && judgeSummary != null && judgeSummary.total > 0 ->
                        "${tab.title} (${judgeSummary.passed}/${judgeSummary.total})"
                    else -> tab.title
                }
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { onSelectTab(tab) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                )
            }
            val (lspLabel, lspActive) = when (lspState) {
                LspServerState.Ready -> "LSP: ON" to true
                LspServerState.Starting -> "LSP: ..." to true
                LspServerState.Suspended -> "LSP: Idle" to false
                LspServerState.Disabled -> "LSP: Off" to false
                LspServerState.NotInstalled -> "LSP: N/A" to false
                LspServerState.Stopped -> "LSP: Off" to false
                is LspServerState.Error -> "LSP: Err" to false
            }
            FilterChip(
                selected = lspActive,
                onClick = onToggleLsp,
                label = { Text(lspLabel, style = MaterialTheme.typography.labelSmall) }
            )
        }
        IconButton(onClick = onCloseDock, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Hide Bottom Panel", modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun BuildOutputView(
    buildLog: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF12151B))
    ) {
        SelectableSection(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 40.dp)
        ) {
            Text(
                text = buildLog.ifBlank { "No build output yet. Tap Build or Run to compile." },
                color = Color(0xFFDCDFE4),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
        if (buildLog.isNotBlank()) {
            CopyIconButton(
                text = buildLog,
                contentDescription = "Copy Build Log",
                tint = Color(0xFFABB2BF),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            )
        }
    }
}

@Composable
private fun ProblemsListView(
    diagnostics: List<CompilerDiagnostic>,
    onJump: (CompilerDiagnostic) -> Unit,
    modifier: Modifier = Modifier
) {
    if (diagnostics.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            SelectableSection {
                Text(
                    text = "No compiler diagnostics.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        return
    }

    LazyColumn(modifier = modifier.fillMaxWidth()) {
        items(diagnostics) { diag ->
            val location = "${diag.filePath.substringAfterLast('/')}:${diag.line}:${diag.column}"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onJump(diag) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val (icon, tint) = when (diag.severity) {
                    DiagnosticSeverity.ERROR -> Icons.Default.Error to MaterialTheme.colorScheme.error
                    DiagnosticSeverity.WARNING -> Icons.Default.Warning to Color(0xFFE5C07B)
                    DiagnosticSeverity.NOTE -> Icons.Default.Info to MaterialTheme.colorScheme.primary
                }
                Icon(icon, contentDescription = diag.severity.name, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                SelectableSection(modifier = Modifier.weight(1f)) {
                    Column {
                        Text(
                            text = diag.message,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = location,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                CopyIconButton(
                    text = "$location: ${diag.message}",
                    contentDescription = "Copy diagnostic",
                    iconSize = 15.dp
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun IdeSettingsDialog(
    settings: IdeSettings,
    onSelectTheme: (EditorThemeId) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onWordWrapChange: (Boolean) -> Unit,
    onLspEnabledChange: (Boolean) -> Unit,
    onClangFormatStyleChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("IDE Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Editor Theme", style = MaterialTheme.typography.labelLarge)
                EditorThemeId.entries.forEach { theme ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTheme(theme) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.editorTheme == theme,
                            onClick = { onSelectTheme(theme) }
                        )
                        Text(theme.displayName, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Text(
                    text = "Font Size: ${settings.fontSizeSp.toInt()} sp",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = settings.fontSizeSp,
                    onValueChange = onFontSizeChange,
                    valueRange = 10f..24f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Word Wrap", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = settings.wordWrap, onCheckedChange = onWordWrapChange)
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("clangd LSP (Mobile Profile)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Disk PCH, malloc-trim, auto-suspend after 2m idle",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = settings.lspEnabled, onCheckedChange = onLspEnabledChange)
                }

                Text("clang-format Fallback Style", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ClangFormatRunner.SUPPORTED_STYLES.forEach { style ->
                        FilterChip(
                            selected = settings.clangFormatStyle == style,
                            onClick = { onClangFormatStyleChange(style) },
                            label = { Text(style) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun NewProjectDialog(
    onCreate: (String, ProjectTemplate) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("my-cpp-app") }
    var selectedTemplate by remember { mutableStateOf(ProjectTemplate.CMAKE_APP) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New C++ Project") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Template", style = MaterialTheme.typography.labelLarge)
                ProjectTemplate.entries.forEach { template ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedTemplate = template }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedTemplate == template,
                            onClick = { selectedTemplate = template }
                        )
                        SelectableSection {
                            Column {
                                Text(template.displayName, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = template.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim(), selectedTemplate) },
                enabled = name.isNotBlank()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun EditorThemeId.toCppEditorTheme(): CppEditorTheme = when (this) {
    EditorThemeId.ONE_DARK -> CppEditorTheme.ONE_DARK
    EditorThemeId.DRACULA -> CppEditorTheme.DRACULA
    EditorThemeId.MONOKAI -> CppEditorTheme.MONOKAI
    EditorThemeId.LIGHT -> CppEditorTheme.LIGHT
}
