package com.dungjax.roicpp.testrunner

import com.dungjax.roicpp.core.common.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists test cases as standard files under `<project>/.roicpp/tests/<target>/`
 * (`01.in`, `01.out`, `config.json`) so they are easy to inspect, copy, and version in Git.
 */
@Singleton
class TestCaseRepository @Inject constructor(
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun testsDirectory(projectRoot: File, target: String): File {
        val safeTarget = target.trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "app" }
        return File(projectRoot, ".roicpp/tests/$safeTarget")
    }

    suspend fun loadConfig(projectRoot: File, target: String): JudgeConfig =
        withContext(ioDispatcher) {
            val file = File(testsDirectory(projectRoot, target), CONFIG_FILE_NAME)
            if (!file.exists()) return@withContext JudgeConfig()
            runCatching {
                json.decodeFromString(JudgeConfig.serializer(), file.readText())
            }.getOrElse { JudgeConfig() }
        }

    suspend fun saveConfig(projectRoot: File, target: String, config: JudgeConfig) =
        withContext(ioDispatcher) {
            val dir = testsDirectory(projectRoot, target).apply { mkdirs() }
            File(dir, CONFIG_FILE_NAME).writeText(
                json.encodeToString(JudgeConfig.serializer(), config)
            )
        }

    suspend fun loadCases(projectRoot: File, target: String): List<TestCaseItem> =
        withContext(ioDispatcher) {
            val dir = testsDirectory(projectRoot, target)
            if (!dir.exists()) return@withContext emptyList()

            val inputFiles = dir.listFiles { f -> f.isFile && f.extension == "in" }
                ?.sortedBy { it.nameWithoutExtension }
                .orEmpty()

            inputFiles.map { inFile ->
                val id = inFile.nameWithoutExtension
                val outFile = File(dir, "$id.out")
                TestCaseItem(
                    id = id,
                    name = id,
                    input = inFile.readText(),
                    expectedOutput = if (outFile.exists()) outFile.readText() else "",
                    inputFile = inFile,
                    expectedFile = outFile
                )
            }
        }

    suspend fun addCase(
        projectRoot: File,
        target: String,
        name: String?,
        input: String,
        expectedOutput: String
    ): TestCaseItem = withContext(ioDispatcher) {
        val dir = testsDirectory(projectRoot, target).apply { mkdirs() }
        val existingIds = dir.listFiles { f -> f.isFile && f.extension == "in" }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            .orEmpty()

        val id = if (!name.isNullOrBlank()) {
            val sanitized = name.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (sanitized.isNotBlank() && sanitized !in existingIds) sanitized
            else nextSequentialId(existingIds)
        } else {
            nextSequentialId(existingIds)
        }

        val inFile = File(dir, "$id.in")
        val outFile = File(dir, "$id.out")
        inFile.writeText(input)
        outFile.writeText(expectedOutput)

        TestCaseItem(
            id = id,
            name = id,
            input = input,
            expectedOutput = expectedOutput,
            inputFile = inFile,
            expectedFile = outFile
        )
    }

    suspend fun updateCase(
        item: TestCaseItem,
        newInput: String,
        newExpectedOutput: String
    ): TestCaseItem = withContext(ioDispatcher) {
        item.inputFile.parentFile?.mkdirs()
        item.inputFile.writeText(newInput)
        item.expectedFile.writeText(newExpectedOutput)
        item.copy(input = newInput, expectedOutput = newExpectedOutput)
    }

    suspend fun deleteCase(item: TestCaseItem) = withContext(ioDispatcher) {
        item.inputFile.delete()
        item.expectedFile.delete()
    }

    private fun nextSequentialId(existingIds: Set<String>): String {
        val maxNum = existingIds.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0
        var candidate = maxNum + 1
        while (formatId(candidate) in existingIds) {
            candidate++
        }
        return formatId(candidate)
    }

    private fun formatId(num: Int): String = num.toString().padStart(2, '0')

    companion object {
        const val CONFIG_FILE_NAME = "config.json"
    }
}
