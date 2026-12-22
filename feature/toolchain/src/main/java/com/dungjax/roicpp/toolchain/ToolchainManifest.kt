package com.dungjax.roicpp.toolchain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ToolchainPackageCategory {
    CORE,
    BUILD_TOOL,
    LSP,
    DEBUGGER,
    VCS,
    LIBRARY
}

@Serializable
data class ToolchainPackageSpec(
    val id: String,
    val name: String,
    val description: String = "",
    val category: ToolchainPackageCategory = ToolchainPackageCategory.CORE,
    val required: Boolean = false,
    val version: String,
    val sizeBytes: Long = 0L,
    val sha256: String,
    val url: String
)

@Serializable
data class ToolchainManifest(
    val schemaVersion: Int = 1,
    val abi: String = "arm64-v8a",
    val prefix: String = "/data/data/com.dungjax.roicpp/files/usr",
    val packages: List<ToolchainPackageSpec> = emptyList()
)

object ToolchainManifestParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }

    fun parse(rawJson: String): ToolchainManifest {
        val manifest = json.decodeFromString(ToolchainManifest.serializer(), rawJson)
        require(manifest.schemaVersion >= 1) { "Unsupported manifest schema version: ${manifest.schemaVersion}" }
        return manifest
    }

    fun encode(manifest: ToolchainManifest): String {
        return json.encodeToString(ToolchainManifest.serializer(), manifest)
    }
}

data class ToolchainStatus(
    val hasClangpp: Boolean,
    val hasCmake: Boolean,
    val hasNinja: Boolean,
    val hasMake: Boolean,
    val hasGit: Boolean,
    val hasClangd: Boolean,
    val hasLldbDap: Boolean,
    val prefixPath: String
) {
    val isCoreReady: Boolean
        get() = hasClangpp
}
