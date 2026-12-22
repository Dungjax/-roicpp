package com.dungjax.roicpp.testrunner

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TestCaseRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun persistsConfigAndManagesCrudUnderDotRoiCppTestsDir() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = TestCaseRepository(dispatcher)
        val projectRoot = tempFolder.newFolder("cp-project")

        val expectedConfig = JudgeConfig(
            timeLimitMs = 1500L,
            memoryLimitMb = 128,
            compareMode = CompareMode.EXACT
        )
        repo.saveConfig(projectRoot, "solver", expectedConfig)
        val loadedConfig = repo.loadConfig(projectRoot, "solver")
        assertThat(loadedConfig).isEqualTo(expectedConfig)
        assertThat(File(projectRoot, ".roicpp/tests/solver/config.json").exists()).isTrue()

        val tc1 = repo.addCase(projectRoot, "solver", null, "2 3\n", "5\n")
        val tc2 = repo.addCase(projectRoot, "solver", null, "10 20\n", "30\n")
        val tcEdge = repo.addCase(projectRoot, "solver", "edge case!", "0 0\n", "0\n")

        assertThat(tc1.id).isEqualTo("01")
        assertThat(tc2.id).isEqualTo("02")
        assertThat(tcEdge.id).isEqualTo("edge_case_")

        val updated = repo.updateCase(tc1, "4 6\n", "10\n")
        assertThat(updated.expectedOutput).isEqualTo("10\n")

        val loadedAll = repo.loadCases(projectRoot, "solver")
        assertThat(loadedAll.map { it.id }).containsExactly("01", "02", "edge_case_").inOrder()
        assertThat(loadedAll.first { it.id == "01" }.input).isEqualTo("4 6\n")

        repo.deleteCase(tc2)
        assertThat(repo.loadCases(projectRoot, "solver").map { it.id }).containsExactly("01", "edge_case_")
    }
}
