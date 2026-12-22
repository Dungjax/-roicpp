package com.dungjax.roicpp.workspace

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.core.data.RecentProjectDao
import com.dungjax.roicpp.core.data.RecentProjectEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class FileNode(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val depth: Int
)

enum class ProjectTemplate(val displayName: String, val description: String) {
    SINGLE_FILE("Single C++20 File", "Minimal main.cpp compiled directly with clang++"),
    GRAPHICS_2D("Graphics 2D Window", "Interactive 60 FPS canvas & touch demo via <roicpp/gfx.hpp>"),
    COMPETITIVE("Competitive Programming", "Fast I/O C++20 template with .roicpp/tests/ layout"),
    CMAKE_APP("CMake Application", "Multi-file CMake + Ninja project with src/ and include/"),
    CMAKE_LIB_CATCH2("CMake Library + Tests", "Reusable static library with app and test executables")
}

@Singleton
class WorkspaceManager @Inject constructor(
    private val recentProjectDao: RecentProjectDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun ensureDefaultProject(projectsRoot: File): File = withContext(ioDispatcher) {
        projectsRoot.mkdirs()
        val starter = File(projectsRoot, "hello-roicpp")
        if (!starter.exists() || !File(starter, "main.cpp").exists()) {
            createProjectFromTemplate(
                projectsRoot = projectsRoot,
                projectName = "hello-roicpp",
                template = ProjectTemplate.SINGLE_FILE
            )
        } else {
            recordRecent(starter)
            starter
        }
    }

    suspend fun createProjectFromTemplate(
        projectsRoot: File,
        projectName: String,
        template: ProjectTemplate
    ): File = withContext(ioDispatcher) {
        val sanitized = projectName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "cpp-project" }
        val projectDir = File(projectsRoot, sanitized)
        projectDir.mkdirs()

        when (template) {
            ProjectTemplate.SINGLE_FILE -> {
                File(projectDir, "main.cpp").writeText(
                    """
                    #include <iostream>
                    #include <string>
                    #include <vector>

                    int main() {
                        std::cout << "Welcome to RoiCpp (Offline C++20 IDE)!" << std::endl;
                        std::cout << "Enter your name: ";
                        std::string name;
                        if (std::getline(std::cin, name) && !name.empty()) {
                            std::cout << "Hello, " << name << "!" << std::endl;
                        }
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                ProjectConfigStore.save(
                    projectDir,
                    RoiCppProjectConfig(
                        name = sanitized,
                        buildSystem = BuildSystemKind.SINGLE_FILE,
                        cppStandard = "c++20",
                        activeTarget = "app"
                    )
                )
            }

            ProjectTemplate.COMPETITIVE -> {
                File(projectDir, "main.cpp").writeText(
                    """
                    #include <bits/stdc++.h>
                    using namespace std;

                    int main() {
                        ios::sync_with_stdio(false);
                        cin.tie(nullptr);

                        int n;
                        if (!(cin >> n)) return 0;
                        long long sum = 0;
                        for (int i = 0; i < n; ++i) {
                            long long x;
                            cin >> x;
                            sum += x;
                        }
                        cout << sum << '\n';
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                val testsDir = File(projectDir, ".roicpp/tests/app")
                testsDir.mkdirs()
                File(testsDir, "01.in").writeText("5\n1 2 3 4 5\n")
                File(testsDir, "01.out").writeText("15\n")
                ProjectConfigStore.save(
                    projectDir,
                    RoiCppProjectConfig(
                        name = sanitized,
                        buildSystem = BuildSystemKind.SINGLE_FILE,
                        cppStandard = "c++20",
                        buildType = CppBuildType.Release,
                        activeTarget = "app"
                    )
                )
            }

            ProjectTemplate.CMAKE_APP -> {
                val srcDir = File(projectDir, "src").apply { mkdirs() }
                val includeDir = File(projectDir, "include").apply { mkdirs() }
                File(includeDir, "greeter.hpp").writeText(
                    """
                    #pragma once
                    #include <string>

                    namespace roicpp {
                        std::string greet(const std::string& name);
                    }
                    """.trimIndent() + "\n"
                )
                File(srcDir, "greeter.cpp").writeText(
                    """
                    #include "greeter.hpp"

                    namespace roicpp {
                        std::string greet(const std::string& name) {
                            return "Hello from CMake, " + name + "!";
                        }
                    }
                    """.trimIndent() + "\n"
                )
                File(srcDir, "main.cpp").writeText(
                    """
                    #include <iostream>
                    #include "greeter.hpp"

                    int main() {
                        std::cout << roicpp::greet("RoiCpp") << std::endl;
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                File(projectDir, "CMakeLists.txt").writeText(
                    """
                    cmake_minimum_required(VERSION 3.20)
                    project($sanitized LANGUAGES CXX)

                    set(CMAKE_CXX_STANDARD 20)
                    set(CMAKE_CXX_STANDARD_REQUIRED ON)
                    set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

                    add_executable(app
                        src/main.cpp
                        src/greeter.cpp
                    )
                    target_include_directories(app PRIVATE include)
                    """.trimIndent() + "\n"
                )
                ProjectConfigStore.save(
                    projectDir,
                    RoiCppProjectConfig(
                        name = sanitized,
                        buildSystem = BuildSystemKind.CMAKE,
                        cppStandard = "c++20",
                        activeTarget = "app"
                    )
                )
            }

            ProjectTemplate.CMAKE_LIB_CATCH2 -> {
                val srcDir = File(projectDir, "src").apply { mkdirs() }
                val includeDir = File(projectDir, "include").apply { mkdirs() }
                val testsDir = File(projectDir, "tests").apply { mkdirs() }

                File(includeDir, "math_utils.hpp").writeText(
                    """
                    #pragma once

                    namespace math_utils {
                        long long gcd(long long a, long long b);
                        long long lcm(long long a, long long b);
                    }
                    """.trimIndent() + "\n"
                )
                File(srcDir, "math_utils.cpp").writeText(
                    """
                    #include "math_utils.hpp"
                    #include <numeric>

                    namespace math_utils {
                        long long gcd(long long a, long long b) { return std::gcd(a, b); }
                        long long lcm(long long a, long long b) { return std::lcm(a, b); }
                    }
                    """.trimIndent() + "\n"
                )
                File(srcDir, "main.cpp").writeText(
                    """
                    #include <iostream>
                    #include "math_utils.hpp"

                    int main() {
                        std::cout << "gcd(42, 56) = " << math_utils::gcd(42, 56) << "\n";
                        std::cout << "lcm(12, 18) = " << math_utils::lcm(12, 18) << "\n";
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                File(testsDir, "test_math.cpp").writeText(
                    """
                    #include <cassert>
                    #include <iostream>
                    #include "math_utils.hpp"

                    // Tip: Install 'catch2' in Package Manager and switch to <catch2/catch_test_macros.hpp>
                    int main() {
                        assert(math_utils::gcd(42, 56) == 14);
                        assert(math_utils::lcm(12, 18) == 36);
                        std::cout << "All math_utils unit tests passed!\n";
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                File(projectDir, "CMakeLists.txt").writeText(
                    """
                    cmake_minimum_required(VERSION 3.20)
                    project($sanitized LANGUAGES CXX)

                    set(CMAKE_CXX_STANDARD 20)
                    set(CMAKE_CXX_STANDARD_REQUIRED ON)
                    set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

                    add_library(math_utils STATIC src/math_utils.cpp)
                    target_include_directories(math_utils PUBLIC include)

                    add_executable(app src/main.cpp)
                    target_link_libraries(app PRIVATE math_utils)

                    add_executable(unit_tests tests/test_math.cpp)
                    target_link_libraries(unit_tests PRIVATE math_utils)
                    """.trimIndent() + "\n"
                )
                ProjectConfigStore.save(
                    projectDir,
                    RoiCppProjectConfig(
                        name = sanitized,
                        buildSystem = BuildSystemKind.CMAKE,
                        cppStandard = "c++20",
                        activeTarget = "app"
                    )
                )
            }

            ProjectTemplate.GRAPHICS_2D -> {
                File(projectDir, "main.cpp").writeText(
                    """
                    #include <roicpp/gfx.hpp>
                    #include <cmath>

                    int main() {
                        roicpp::gfx::Window win;
                        float bx = win.width() * 0.5f;
                        float by = win.height() * 0.5f;
                        float vx = 5.0f;
                        float vy = 6.0f;
                        float touchX = bx;
                        float touchY = by;
                        bool touching = false;

                        while (!win.shouldClose()) {
                            for (const auto& ev : win.pollEvents()) {
                                if (ev.type == roicpp::gfx::EventType::TouchDown ||
                                    ev.type == roicpp::gfx::EventType::TouchMove) {
                                    touchX = ev.x;
                                    touchY = ev.y;
                                    touching = true;
                                } else if (ev.type == roicpp::gfx::EventType::TouchUp) {
                                    touching = false;
                                }
                            }

                            if (touching) {
                                bx += (touchX - bx) * 0.18f;
                                by += (touchY - by) * 0.18f;
                            } else {
                                bx += vx;
                                by += vy;
                                if (bx < 50 || bx > win.width() - 50) vx = -vx;
                                if (by < 50 || by > win.height() - 50) vy = -vy;
                            }

                            win.clear(18, 22, 30);
                            win.fillRect(24, 96, win.width() - 48, 4, {97, 175, 239, 255});
                            win.fillCircle(static_cast<int>(bx), static_cast<int>(by), 50, {97, 175, 239, 255});
                            win.fillCircle(static_cast<int>(bx), static_cast<int>(by), 26, {152, 195, 121, 255});
                            if (touching) {
                                win.drawLine(
                                    static_cast<int>(bx), static_cast<int>(by),
                                    static_cast<int>(touchX), static_cast<int>(touchY),
                                    {229, 192, 123, 255}
                                );
                            }
                            win.present();
                        }
                        return 0;
                    }
                    """.trimIndent() + "\n"
                )
                ProjectConfigStore.save(
                    projectDir,
                    RoiCppProjectConfig(
                        name = sanitized,
                        buildSystem = BuildSystemKind.SINGLE_FILE,
                        cppStandard = "c++20",
                        activeTarget = "app"
                    )
                )
            }
        }

        recordRecent(projectDir)
        projectDir
    }

    suspend fun listProjects(projectsRoot: File): List<File> = withContext(ioDispatcher) {
        projectsRoot.mkdirs()
        projectsRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    suspend fun flattenTree(
        root: File,
        expandedDirs: Set<String>
    ): List<FileNode> = withContext(ioDispatcher) {
        val result = mutableListOf<FileNode>()
        fun walk(dir: File, depth: Int) {
            val children = dir.listFiles()
                ?.filterNot { it.name == "build" || it.name == ".git" }
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                ?: return
            for (child in children) {
                result += FileNode(
                    file = child,
                    name = child.name,
                    isDirectory = child.isDirectory,
                    depth = depth
                )
                if (child.isDirectory && child.absolutePath in expandedDirs) {
                    walk(child, depth + 1)
                }
            }
        }
        walk(root, 0)
        result
    }

    suspend fun createFile(parentDir: File, fileName: String, initialContent: String = ""): File =
        withContext(ioDispatcher) {
            val target = File(parentDir, fileName.trim())
            target.parentFile?.mkdirs()
            if (!target.exists()) {
                target.writeText(initialContent)
            }
            target
        }

    suspend fun createDirectory(parentDir: File, dirName: String): File = withContext(ioDispatcher) {
        val target = File(parentDir, dirName.trim())
        target.mkdirs()
        target
    }

    suspend fun renameEntry(file: File, newName: String): File = withContext(ioDispatcher) {
        val dest = File(file.parentFile, newName.trim())
        if (!file.renameTo(dest)) {
            throw IllegalStateException("Failed to rename ${file.name} to $newName")
        }
        dest
    }

    suspend fun deleteEntry(file: File): Boolean = withContext(ioDispatcher) {
        if (file.isDirectory) file.deleteRecursively() else file.delete()
    }

    suspend fun readText(file: File): String = withContext(ioDispatcher) {
        if (file.exists() && file.isFile) file.readText() else ""
    }

    suspend fun writeText(file: File, content: String) = withContext(ioDispatcher) {
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    suspend fun exportProjectZip(projectDir: File, outputStream: OutputStream): Int =
        withContext(ioDispatcher) {
            var count = 0
            val rootPath = projectDir.canonicalPath
            ZipOutputStream(outputStream.buffered()).use { zos ->
                projectDir.walkTopDown()
                    .filter { file ->
                        val rel = file.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
                        file.isFile && !rel.startsWith("build/") && rel != "build"
                    }
                    .forEach { file ->
                        val entryName = file.canonicalPath
                            .removePrefix(rootPath)
                            .trimStart(File.separatorChar)
                            .replace(File.separatorChar, '/')
                        zos.putNextEntry(ZipEntry(entryName))
                        file.inputStream().buffered().use { it.copyTo(zos) }
                        zos.closeEntry()
                        count++
                    }
            }
            count
        }

    suspend fun importProjectZip(
        projectsRoot: File,
        projectName: String,
        inputStream: InputStream
    ): File = withContext(ioDispatcher) {
        val sanitized = projectName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "imported-project" }
        val destDir = File(projectsRoot, sanitized).apply { mkdirs() }
        val canonicalDest = destDir.canonicalPath + File.separator

        ZipInputStream(inputStream.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException("Blocked zip-slip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().buffered().use { out -> zis.copyTo(out) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        recordRecent(destDir)
        destDir
    }

    private suspend fun recordRecent(projectDir: File) {
        recentProjectDao.upsert(
            RecentProjectEntity(
                path = projectDir.absolutePath,
                name = projectDir.name,
                lastOpenedEpochMs = System.currentTimeMillis()
            )
        )
    }
}
