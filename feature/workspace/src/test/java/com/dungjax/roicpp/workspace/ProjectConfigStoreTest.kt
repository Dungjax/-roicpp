package com.dungjax.roicpp.workspace

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectConfigStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripsRoiCppJsonConfig() {
        val projectDir = tempFolder.newFolder("demo")
        val expected = RoiCppProjectConfig(
            name = "demo",
            buildSystem = BuildSystemKind.CMAKE,
            cppStandard = "c++23",
            buildType = CppBuildType.Release,
            activeTarget = "solver",
            compilerFlags = listOf("-Wall", "-O3"),
            runArgs = listOf("--fast"),
            env = mapOf("MODE" to "TEST"),
            externalBuildDir = true
        )

        ProjectConfigStore.save(projectDir, expected)
        val loaded = ProjectConfigStore.load(projectDir)

        assertThat(loaded).isEqualTo(expected)
    }

    @Test
    fun detectsBuildSystemAutomatically() {
        val cmakeDir = tempFolder.newFolder("cmake-proj")
        File(cmakeDir, "CMakeLists.txt").writeText("cmake_minimum_required(VERSION 3.20)")
        assertThat(
            ProjectConfigStore.detectEffectiveBuildSystem(cmakeDir, RoiCppProjectConfig())
        ).isEqualTo(BuildSystemKind.CMAKE)

        val makeDir = tempFolder.newFolder("make-proj")
        File(makeDir, "Makefile").writeText("all:\n\techo ok")
        assertThat(
            ProjectConfigStore.detectEffectiveBuildSystem(makeDir, RoiCppProjectConfig())
        ).isEqualTo(BuildSystemKind.MAKEFILE)

        val singleDir = tempFolder.newFolder("single-proj")
        File(singleDir, "main.cpp").writeText("int main(){}")
        assertThat(
            ProjectConfigStore.detectEffectiveBuildSystem(singleDir, RoiCppProjectConfig())
        ).isEqualTo(BuildSystemKind.SINGLE_FILE)
    }

    @Test
    fun routesExternalStorageProjectsToInternalBuildsCache() {
        val internalProjects = tempFolder.newFolder("internal-projects")
        val buildsCache = tempFolder.newFolder("builds-cache")
        val externalProject = tempFolder.newFolder("sdcard-project")

        val resolved = ProjectConfigStore.resolveBuildDir(
            projectRoot = externalProject,
            config = RoiCppProjectConfig(name = "sdcard-project", externalBuildDir = false),
            internalProjectsRoot = internalProjects,
            buildsCacheDir = buildsCache
        )

        assertThat(resolved.canonicalPath).startsWith(buildsCache.canonicalPath)
        assertThat(resolved.exists()).isTrue()
    }
}
