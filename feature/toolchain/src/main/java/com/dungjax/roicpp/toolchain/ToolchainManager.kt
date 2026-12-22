package com.dungjax.roicpp.toolchain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.dungjax.roicpp.core.common.HashUtils
import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.core.data.InstalledPackageDao
import com.dungjax.roicpp.core.data.InstalledPackageEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ToolchainInstallState {
    data object Idle : ToolchainInstallState
    data class Downloading(val packageName: String, val bytesRead: Long, val totalBytes: Long) : ToolchainInstallState
    data class Verifying(val packageName: String) : ToolchainInstallState
    data class Extracting(val packageName: String, val entriesExtracted: Int, val currentEntry: String) : ToolchainInstallState
    data class Completed(val message: String, val suggestedCommand: String? = null) : ToolchainInstallState
    data class Failed(val errorMessage: String) : ToolchainInstallState
}

@Singleton
class ToolchainManager @Inject constructor(
    @ApplicationContext private val context: Context,
    val paths: ToolchainPaths,
    private val installedPackageDao: InstalledPackageDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _installState = MutableStateFlow<ToolchainInstallState>(ToolchainInstallState.Idle)
    val installState: StateFlow<ToolchainInstallState> = _installState.asStateFlow()

    private val _termuxIndex = MutableStateFlow<Map<String, TermuxPackageEntry>>(emptyMap())
    val termuxIndex: StateFlow<Map<String, TermuxPackageEntry>> = _termuxIndex.asStateFlow()

    val installedPackagesFlow: Flow<List<InstalledPackageEntity>> = installedPackageDao.observeAll()

    fun inspectStatus(): ToolchainStatus {
        paths.ensureBaseDirectories()
        ToolchainPackageVerifier.ensureClangConfigs(paths.prefixDir)
        return ToolchainStatus(
            hasClangpp = paths.clangppBinary.exists() && paths.clangppBinary.canExecute(),
            hasCmake = paths.cmakeBinary.exists() && paths.cmakeBinary.canExecute(),
            hasNinja = paths.ninjaBinary.exists() && paths.ninjaBinary.canExecute(),
            hasMake = paths.makeBinary.exists() && paths.makeBinary.canExecute(),
            hasGit = paths.gitBinary.exists() && paths.gitBinary.canExecute(),
            hasClangd = paths.clangdBinary.exists() && paths.clangdBinary.canExecute(),
            hasLldbDap = paths.lldbDapBinary.exists() && paths.lldbDapBinary.canExecute(),
            prefixPath = paths.prefixDir.absolutePath
        )
    }

    suspend fun fetchManifest(manifestUrl: String): Result<ToolchainManifest> = withContext(ioDispatcher) {
        runCatching {
            val request = Request.Builder().url(manifestUrl).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} while fetching manifest from $manifestUrl")
                }
                val body = response.body?.string() ?: throw IOException("Empty manifest response")
                ToolchainManifestParser.parse(body)
            }
        }
    }

    suspend fun refreshTermuxIndex(forceRefresh: Boolean = false): Result<Int> = withContext(ioDispatcher) {
        runCatching {
            paths.ensureBaseDirectories()
            val cacheFile = File(paths.tmpDir, "termux-packages-aarch64.txt")
            val index = TermuxAptRepository.loadOrFetchIndex(httpClient, cacheFile, forceRefresh)
            _termuxIndex.value = index
            index.size
        }
    }

    /**
     * Installs any ARM64 Bionic package (and its transitive dependencies) directly from Termux's
     * APT repository into RoiCpp's PREFIX with SHA-256 verification.
     */
    suspend fun installTermuxPackage(packageName: String): Result<ToolchainStatus> = withContext(ioDispatcher) {
        runCatching {
            paths.ensureBaseDirectories()
            val index = _termuxIndex.value.ifEmpty {
                val cacheFile = File(paths.tmpDir, "termux-packages-aarch64.txt")
                val fetched = TermuxAptRepository.loadOrFetchIndex(httpClient, cacheFile, false)
                _termuxIndex.value = fetched
                fetched
            }

            val installedRows = installedPackageDao.observeAll().first()
            val alreadyTermux = installedRows
                .map { it.id }
                .filter { it.startsWith("termux:") }
                .map { it.removePrefix("termux:") }
                .toSet()

            // Skip giant core packages if core-clang is already present on disk
            val skipSet = buildSet {
                addAll(TermuxAptRepository.DEFAULT_SKIP)
                if (paths.clangppBinary.exists()) {
                    add("clang")
                    add("llvm")
                    add("libllvm")
                    add("lld")
                    add("ndk-sysroot")
                    add("libcompiler-rt")
                }
            }

            val plan = TermuxAptRepository.resolveDependencies(
                roots = listOf(packageName),
                index = index,
                alreadyInstalled = alreadyTermux,
                skip = skipSet
            )

            if (plan.isEmpty()) {
                val status = inspectStatus()
                _installState.value = ToolchainInstallState.Completed("'$packageName' is already installed.")
                return@runCatching status
            }

            var totalFiles = 0
            for ((idx, entry) in plan.withIndex()) {
                val label = "${entry.name} (${idx + 1}/${plan.size})"
                val tempDeb = File(paths.tmpDir, "${entry.name}-${System.currentTimeMillis()}.deb")
                try {
                    downloadDeb(entry, label, tempDeb)

                    _installState.value = ToolchainInstallState.Verifying(label)
                    val actualSha = HashUtils.sha256Hex(tempDeb)
                    if (entry.sha256.isNotBlank() && !actualSha.equals(entry.sha256, ignoreCase = true)) {
                        throw SecurityException(
                            "SHA-256 mismatch for ${entry.name}: expected ${entry.sha256}, got $actualSha"
                        )
                    }

                    val extracted = DebExtractor.extract(
                        debFile = tempDeb,
                        destinationPrefixDir = paths.prefixDir
                    ) { progress ->
                        _installState.value = ToolchainInstallState.Extracting(
                            packageName = label,
                            entriesExtracted = progress.entriesExtracted,
                            currentEntry = progress.currentEntry
                        )
                    }
                    totalFiles += extracted

                    installedPackageDao.upsert(
                        InstalledPackageEntity(
                            id = "termux:${entry.name}",
                            name = entry.name,
                            version = entry.version,
                            sha256 = actualSha,
                            installedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                } finally {
                    tempDeb.delete()
                }
            }

            val status = inspectStatus()
            _installState.value = ToolchainInstallState.Completed(
                "Installed $packageName (+${plan.size - 1} deps, $totalFiles files)"
            )
            status
        }.onFailure { err ->
            _installState.value = ToolchainInstallState.Failed(err.message ?: "Failed to install '$packageName'")
        }
    }

    suspend fun installPackage(spec: ToolchainPackageSpec): Result<ToolchainStatus> = withContext(ioDispatcher) {
        runCatching {
            paths.ensureBaseDirectories()
            val ext = when {
                spec.url.endsWith(".tar.zst", ignoreCase = true) -> ".tar.zst"
                spec.url.endsWith(".tar.xz", ignoreCase = true) -> ".tar.xz"
                spec.url.endsWith(".tar.gz", ignoreCase = true) -> ".tar.gz"
                else -> ".tar.zst"
            }
            val tempArchive = File(paths.tmpDir, "${spec.id}-${System.currentTimeMillis()}$ext")

            try {
                downloadToFile(spec.url, spec.name, spec.sizeBytes, tempArchive)

                _installState.value = ToolchainInstallState.Verifying(spec.name)
                val actualSha = HashUtils.sha256Hex(tempArchive)
                if (spec.sha256.isNotBlank() && !actualSha.equals(spec.sha256, ignoreCase = true)) {
                    throw SecurityException(
                        "SHA-256 mismatch for ${spec.id}: expected ${spec.sha256}, got $actualSha"
                    )
                }

                val extracted = TarballExtractor.extract(
                    archiveFile = tempArchive,
                    destinationDir = paths.prefixDir
                ) { progress ->
                    _installState.value = ToolchainInstallState.Extracting(
                        packageName = spec.name,
                        entriesExtracted = progress.entriesExtracted,
                        currentEntry = progress.currentEntry
                    )
                }

                val missingBins = ToolchainPackageVerifier.missingExecutables(spec.id, paths.prefixDir)
                if (extracted == 0 || missingBins.isNotEmpty()) {
                    val detail = if (missingBins.isNotEmpty()) {
                        "Missing executable(s) after extraction: ${missingBins.joinToString(", ")}"
                    } else {
                        "Archive contained no files"
                    }
                    throw IOException(
                        "Package '${spec.id}' is incomplete or an empty placeholder ($detail). Refresh manifest and retry."
                    )
                }

                installedPackageDao.upsert(
                    InstalledPackageEntity(
                        id = spec.id,
                        name = spec.name,
                        version = spec.version,
                        sha256 = actualSha,
                        installedAtEpochMs = System.currentTimeMillis()
                    )
                )

                val status = inspectStatus()
                _installState.value = ToolchainInstallState.Completed(
                    "Installed ${spec.name} v${spec.version} ($extracted files)"
                )
                status
            } finally {
                tempArchive.delete()
            }
        }.onFailure { err ->
            _installState.value = ToolchainInstallState.Failed(err.message ?: "Installation failed")
        }
    }

    /**
     * Downloads any GitHub repository URL or direct archive URL (.tar.gz, .tar.xz, .tar.zst, .zip),
     * auto-detects whether it is a prebuilt library or source code (e.g., SDL3), and places it safely
     * into $PREFIX/local or $PREFIX/local/src/<name>.
     */
    suspend fun installFromUrlOrGitHub(rawUrl: String): Result<ImportedArchiveResult> = withContext(ioDispatcher) {
        runCatching {
            paths.ensureBaseDirectories()
            val (downloadUrl, derivedName) = SourceArchiveHelper.normalizeDownloadUrl(rawUrl)
            val safeFileName = derivedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val tempArchive = File(paths.tmpDir, "url-${System.currentTimeMillis()}-$safeFileName")
            try {
                downloadToFile(downloadUrl, derivedName, -1L, tempArchive)
                extractAndInstallSmart(tempArchive, derivedName)
            } finally {
                tempArchive.delete()
            }
        }.onFailure { err ->
            _installState.value = ToolchainInstallState.Failed(err.message ?: "URL library install failed")
        }
    }

    suspend fun installOfflineArchive(
        sourceUri: Uri,
        displayName: String
    ): Result<ToolchainStatus> = withContext(ioDispatcher) {
        runCatching {
            paths.ensureBaseDirectories()
            val resolvedName = resolveDisplayName(sourceUri)
                ?.takeIf { it.isNotBlank() }
                ?: displayName.ifBlank { "offline-toolchain.tar.zst" }
            val safeFileName = resolvedName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val tempArchive = File(paths.tmpDir, "import-${System.currentTimeMillis()}-$safeFileName")
            try {
                _installState.value = ToolchainInstallState.Downloading(resolvedName, 0L, -1L)
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(tempArchive).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        var read = input.read(buffer)
                        while (read >= 0) {
                            if (read > 0) {
                                output.write(buffer, 0, read)
                                copied += read
                                _installState.value = ToolchainInstallState.Downloading(resolvedName, copied, -1L)
                            }
                            read = input.read(buffer)
                        }
                    }
                } ?: throw IOException("Unable to read selected archive URI")

                extractAndInstallSmart(tempArchive, resolvedName)
                inspectStatus()
            } finally {
                tempArchive.delete()
            }
        }.onFailure { err ->
            _installState.value = ToolchainInstallState.Failed(err.message ?: "Offline import failed")
        }
    }

    private suspend fun extractAndInstallSmart(
        archiveFile: File,
        displayName: String
    ): ImportedArchiveResult {
        _installState.value = ToolchainInstallState.Verifying(displayName)
        val sha = HashUtils.sha256Hex(archiveFile)

        // Handle .deb files picked directly from device storage!
        if (displayName.lowercase().endsWith(".deb")) {
            val extracted = DebExtractor.extract(
                debFile = archiveFile,
                destinationPrefixDir = paths.prefixDir
            ) { progress ->
                _installState.value = ToolchainInstallState.Extracting(
                    packageName = displayName,
                    entriesExtracted = progress.entriesExtracted,
                    currentEntry = progress.currentEntry
                )
            }
            val pkgId = displayName.substringBefore('_').removeSuffix(".deb")
            installedPackageDao.upsert(
                InstalledPackageEntity(
                    id = "termux:$pkgId",
                    name = displayName,
                    version = "local-deb",
                    sha256 = sha,
                    installedAtEpochMs = System.currentTimeMillis()
                )
            )
            _installState.value = ToolchainInstallState.Completed("Installed .deb $displayName ($extracted files)")
            return ImportedArchiveResult(
                kind = ImportedArchiveKind.PREBUILT_LIBRARY,
                libraryName = pkgId,
                installDir = paths.prefixDir,
                filesCount = extracted
            )
        }

        val stageDir = File(paths.tmpDir, "stage-${System.currentTimeMillis()}")
        try {
            val extracted = if (SourceArchiveHelper.isZipFile(archiveFile)) {
                _installState.value = ToolchainInstallState.Extracting(displayName, 0, "zip")
                SourceArchiveHelper.extractZip(archiveFile, stageDir)
            } else {
                TarballExtractor.extract(
                    archiveFile = archiveFile,
                    destinationDir = stageDir
                ) { progress ->
                    _installState.value = ToolchainInstallState.Extracting(
                        packageName = displayName,
                        entriesExtracted = progress.entriesExtracted,
                        currentEntry = progress.currentEntry
                    )
                }
            }

            if (extracted == 0) {
                throw IOException("Archive '$displayName' contained no files.")
            }

            val (kind, contentRoot) = SourceArchiveHelper.classifyExtractedRoot(stageDir)
            val topDirName = if (contentRoot != stageDir) contentRoot.name else null
            val libName = SourceArchiveHelper.deriveLibraryName(displayName, topDirName)

            val result = when (kind) {
                ImportedArchiveKind.CORE_TOOLCHAIN -> {
                    copyDirectoryContents(contentRoot, paths.prefixDir)
                    installedPackageDao.upsert(
                        InstalledPackageEntity(
                            id = "offline-${sha.take(8)}",
                            name = displayName,
                            version = "local",
                            sha256 = sha,
                            installedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    _installState.value = ToolchainInstallState.Completed(
                        "Imported core toolchain $displayName ($extracted files)"
                    )
                    ImportedArchiveResult(kind, libName, paths.prefixDir, extracted)
                }

                ImportedArchiveKind.PREBUILT_LIBRARY -> {
                    copyDirectoryContents(contentRoot, paths.localDir)
                    installedPackageDao.upsert(
                        InstalledPackageEntity(
                            id = "lib:$libName",
                            name = libName,
                            version = "local",
                            sha256 = sha,
                            installedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    _installState.value = ToolchainInstallState.Completed(
                        "Installed prebuilt library '$libName' to \$PREFIX/local ($extracted files)"
                    )
                    ImportedArchiveResult(kind, libName, paths.localDir, extracted)
                }

                ImportedArchiveKind.SOURCE_LIBRARY -> {
                    val destSrc = File(paths.localSrcDir, libName)
                    if (destSrc.exists()) destSrc.deleteRecursively()
                    destSrc.mkdirs()
                    copyDirectoryContents(contentRoot, destSrc)

                    val buildCmd = if (File(destSrc, "CMakeLists.txt").isFile) {
                        val bDir = File(paths.buildsCacheDir, "lib-$libName").absolutePath
                        "cmake -S \"${destSrc.absolutePath}\" -B \"$bDir\" -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=\"${paths.localDir.absolutePath}\" && ninja -C \"$bDir\" && cmake --install \"$bDir\""
                    } else {
                        null
                    }
                    installedPackageDao.upsert(
                        InstalledPackageEntity(
                            id = "src:$libName",
                            name = "$libName (source)",
                            version = "src",
                            sha256 = sha,
                            installedAtEpochMs = System.currentTimeMillis()
                        )
                    )
                    _installState.value = ToolchainInstallState.Completed(
                        message = "Extracted source library '$libName' to ${destSrc.absolutePath} ($extracted files)." +
                            if (buildCmd != null) " Tap 'Build in Shell' to compile & install." else "",
                        suggestedCommand = buildCmd
                    )
                    ImportedArchiveResult(
                        kind = kind,
                        libraryName = libName,
                        installDir = destSrc,
                        filesCount = extracted,
                        cmakeSnippet = "add_subdirectory(\"${destSrc.absolutePath}\" build_$libName)",
                        suggestedBuildCommand = buildCmd
                    )
                }
            }
            return result
        } finally {
            stageDir.deleteRecursively()
        }
    }

    private fun copyDirectoryContents(src: File, dst: File) {
        dst.mkdirs()
        src.walkTopDown().forEach { entry ->
            if (entry == src) return@forEach
            val rel = entry.relativeTo(src).path
            val target = File(dst, rel)
            if (entry.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                val isSym = java.nio.file.Files.isSymbolicLink(entry.toPath())
                if (isSym) {
                    val linkTarget = java.nio.file.Files.readSymbolicLink(entry.toPath())
                    if (java.nio.file.Files.exists(target.toPath()) || java.nio.file.Files.isSymbolicLink(target.toPath())) {
                        java.nio.file.Files.delete(target.toPath())
                    }
                    java.nio.file.Files.createSymbolicLink(target.toPath(), linkTarget)
                } else {
                    entry.copyTo(target, overwrite = true)
                    if (entry.canExecute()) target.setExecutable(true, false)
                    target.setReadable(true, false)
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()

    fun resetInstallState() {
        _installState.value = ToolchainInstallState.Idle
    }

    private fun downloadDeb(entry: TermuxPackageEntry, label: String, target: File) {
        var lastError: Throwable? = null
        for (base in TermuxAptRepository.MIRROR_BASES) {
            val url = "$base/${entry.filename}"
            try {
                downloadToFile(url, label, entry.sizeBytes, target)
                return
            } catch (t: Throwable) {
                lastError = t
                target.delete()
            }
        }
        throw IOException("Failed downloading ${entry.name}: ${lastError?.message ?: "unknown"}", lastError)
    }

    private fun downloadToFile(url: String, label: String, expectedBytes: Long, target: File) {
        val request = Request.Builder().url(url).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} downloading $url")
            }
            val body = response.body ?: throw IOException("Empty download body for $label")
            val total = body.contentLength().takeIf { it > 0 } ?: expectedBytes
            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    var read = input.read(buffer)
                    while (read >= 0) {
                        if (read > 0) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            _installState.value = ToolchainInstallState.Downloading(
                                packageName = label,
                                bytesRead = downloaded,
                                totalBytes = total
                            )
                        }
                        read = input.read(buffer)
                    }
                }
            }
        }
    }
}
