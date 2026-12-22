package com.dungjax.roicpp.workspace

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BuildTargetParserTest {

    @Test
    fun parsesCmakeExecutablesAndResolvesProjectName() {
        val cmake = """
            cmake_minimum_required(VERSION 3.20)
            project(roicpp_demo LANGUAGES CXX)

            # add_executable(commented_out main.cpp)
            add_executable(${'$'}{PROJECT_NAME}
                src/main.cpp
            )
            add_executable(unit_tests tests/test_math.cpp)
            add_library(math_utils STATIC src/math.cpp)
        """.trimIndent()

        val targets = BuildTargetParser.parseCmakeExecutables(cmake)
        assertThat(targets).containsExactly("roicpp_demo", "unit_tests").inOrder()
    }

    @Test
    fun parsesMakefileExecutableTargetsIgnoringUtilityTargets() {
        val makefile = """
            .PHONY: all clean
            all: solver bench

            solver: main.cpp
            	clang++ -std=c++20 main.cpp -o solver

            bench: bench.cpp
            	clang++ -O2 bench.cpp -o bench

            clean:
            	rm -f solver bench
        """.trimIndent()

        val targets = BuildTargetParser.parseMakefileTargets(makefile)
        assertThat(targets).containsExactly("solver", "bench").inOrder()
    }
}
