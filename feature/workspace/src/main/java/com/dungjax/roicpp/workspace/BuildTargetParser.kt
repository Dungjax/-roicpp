package com.dungjax.roicpp.workspace

import java.io.File

object BuildTargetParser {

    // Matches add_executable(target_name ...) across single or multiple lines
    private val cmakeExecutableRegex = Regex(
        """add_executable\s*\(\s*([A-Za-z0-9_.\-${'$'}{}]+)""",
        setOf(RegexOption.IGNORE_CASE)
    )

    // Matches top-level Makefile targets like "app: main.o" while ignoring .PHONY / special targets
    private val makefileTargetRegex = Regex(
        """^([A-Za-z0-9_.\-]+)\s*:(?!=)"""
    )

    private val ignoredMakeTargets = setOf(
        "all", "clean", "install", "uninstall", "distclean", "check", "test", "help", ".PHONY"
    )

    fun discoverTargets(projectRoot: File): List<String> {
        val cmakeFile = File(projectRoot, "CMakeLists.txt")
        if (cmakeFile.exists()) {
            val targets = parseCmakeExecutables(cmakeFile.readText())
            if (targets.isNotEmpty()) return targets
        }

        val makefile = File(projectRoot, "Makefile").takeIf { it.exists() }
            ?: File(projectRoot, "makefile").takeIf { it.exists() }
        if (makefile != null) {
            val targets = parseMakefileTargets(makefile.readText())
            if (targets.isNotEmpty()) return targets
        }

        return listOf("app")
    }

    fun parseCmakeExecutables(cmakeContent: String): List<String> {
        val stripped = cmakeContent.lineSequence()
            .map { line -> line.substringBefore('#') }
            .joinToString("\n")

        val projectName = Regex("""project\s*\(\s*([A-Za-z0-9_.\-]+)""", RegexOption.IGNORE_CASE)
            .find(stripped)
            ?.groupValues
            ?.getOrNull(1)

        return cmakeExecutableRegex.findAll(stripped)
            .map { it.groupValues[1].trim() }
            .map { raw ->
                if (raw == "\${PROJECT_NAME}" && !projectName.isNullOrBlank()) {
                    projectName
                } else {
                    raw
                }
            }
            .filter { it.isNotBlank() && !it.startsWith("\${") }
            .distinct()
            .toList()
    }

    fun parseMakefileTargets(makefileContent: String): List<String> {
        return makefileContent.lineSequence()
            .filterNot { it.startsWith("\t") || it.trimStart().startsWith("#") }
            .mapNotNull { line -> makefileTargetRegex.find(line)?.groupValues?.getOrNull(1) }
            .filter { it !in ignoredMakeTargets && !it.startsWith(".") }
            .distinct()
            .toList()
    }
}
