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
    data class Completed(val message: String) : ToolchainInstallState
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
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _installState = MutableStateFlow<ToolchainInstallState>(ToolchainInstallState.Idle)
    val installState: StateFlow<ToolchainInstallState> = _installState.asStateFlow()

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
                downloadToFile(spec, tempArchive)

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

                _installState.value = ToolchainInstallState.Verifying(resolvedName)
                val sha = HashUtils.sha256Hex(tempArchive)

                val extracted = TarballExtractor.extract(
                    archiveFile = tempArchive,
                    destinationDir = paths.prefixDir
                ) { progress ->
                    _installState.value = ToolchainInstallState.Extracting(
                        packageName = resolvedName,
                        entriesExtracted = progress.entriesExtracted,
                        currentEntry = progress.currentEntry
                    )
                }

                if (extracted == 0) {
                    throw IOException("Archive '$resolvedName' contained no files.")
                }

                installedPackageDao.upsert(
                    InstalledPackageEntity(
                        id = "offline-${sha.take(8)}",
                        name = resolvedName,
                        version = "local",
                        sha256 = sha,
                        installedAtEpochMs = System.currentTimeMillis()
                    )
                )

                val status = inspectStatus()
                _installState.value = ToolchainInstallState.Completed(
                    "Imported $resolvedName ($extracted files)"
                )
                status
            } finally {
                tempArchive.delete()
            }
        }.onFailure { err ->
            _installState.value = ToolchainInstallState.Failed(err.message ?: "Offline import failed")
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

    private fun downloadToFile(spec: ToolchainPackageSpec, target: File) {
        val request = Request.Builder().url(spec.url).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} downloading ${spec.url}")
            }
            val body = response.body ?: throw IOException("Empty download body for ${spec.id}")
            val total = body.contentLength().takeIf { it > 0 } ?: spec.sizeBytes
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
                                packageName = spec.name,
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
