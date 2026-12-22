package com.dungjax.roicpp.workspace

import com.dungjax.roicpp.core.common.HashUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class BuildSystemKind {
    AUTO,
    SINGLE_FILE,
    CMAKE,
    MAKEFILE
}

@Serializable
enum class CppBuildType {
    Debug,
    Release
}

@Serializable
data class RoiCppProjectConfig(
    val name: String = "roicpp-project",
    val buildSystem: BuildSystemKind = BuildSystemKind.AUTO,
    val cppStandard: String = "c++20",
    val buildType: CppBuildType = CppBuildType.Debug,
    val activeTarget: String = "app",
    val compilerFlags: List<String> = listOf("-Wall", "-Wextra"),
    val cmakeArgs: List<String> = emptyList(),
    val runArgs: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val externalBuildDir: Boolean = false
)

object ProjectConfigStore {
    const val CONFIG_FILE_NAME = "roicpp.json"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun load(projectRoot: File): RoiCppProjectConfig {
        val file = File(projectRoot, CONFIG_FILE_NAME)
        if (!file.exists()) {
            return RoiCppProjectConfig(name = projectRoot.name)
        }
        return runCatching {
            json.decodeFromString(RoiCppProjectConfig.serializer(), file.readText())
        }.getOrElse {
            RoiCppProjectConfig(name = projectRoot.name)
        }
    }

    fun save(projectRoot: File, config: RoiCppProjectConfig) {
        projectRoot.mkdirs()
        val file = File(projectRoot, CONFIG_FILE_NAME)
        file.writeText(json.encodeToString(RoiCppProjectConfig.serializer(), config))
    }

    fun parse(rawJson: String): RoiCppProjectConfig {
        return json.decodeFromString(RoiCppProjectConfig.serializer(), rawJson)
    }

    fun encode(config: RoiCppProjectConfig): String {
        return json.encodeToString(RoiCppProjectConfig.serializer(), config)
    }

    fun detectEffectiveBuildSystem(projectRoot: File, config: RoiCppProjectConfig): BuildSystemKind {
        if (config.buildSystem != BuildSystemKind.AUTO) return config.buildSystem
        return when {
            File(projectRoot, "CMakeLists.txt").exists() -> BuildSystemKind.CMAKE
            File(projectRoot, "Makefile").exists() || File(projectRoot, "makefile").exists() ->
                BuildSystemKind.MAKEFILE
            else -> BuildSystemKind.SINGLE_FILE
        }
    }

    /**
     * Resolves a writable + executable build directory.
     * If source resides on external storage (e.g. /sdcard where exec is blocked) or externalBuildDir=true,
     * routes build artifacts into app-internal buildsCacheDir/<hash>.
     */
    fun resolveBuildDir(
        projectRoot: File,
        config: RoiCppProjectConfig,
        internalProjectsRoot: File,
        buildsCacheDir: File
    ): File {
        val projectCanonical = projectRoot.canonicalPath
        val internalCanonical = internalProjectsRoot.canonicalPath
        val isInsideInternalStorage = projectCanonical.startsWith(internalCanonical)
        val buildDir = if (config.externalBuildDir || !isInsideInternalStorage) {
            val hash = HashUtils.sha256Hex(projectCanonical).take(12)
            File(buildsCacheDir, "${projectRoot.name}-$hash")
        } else {
            File(projectRoot, "build")
        }
        buildDir.mkdirs()
        return buildDir
    }
}
