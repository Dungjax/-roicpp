package com.dungjax.roicpp.build

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiagnosticParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesClangErrorsWarningsNotesAndAnsiCodes() {
        val projectRoot = tempFolder.newFolder("sample-proj")
        val raw = """
            ${'\u001B'}[1msrc/main.cpp:14:9: ${'\u001B'}[0;1;31merror: ${'\u001B'}[0mexpected ';' after expression
            src/main.cpp:8:5: warning: unused variable 'x' [-Wunused-variable]
            include/utils.hpp:3:1: note: declared here
            src/main.cpp:2:10: fatal error: 'missing.hpp' file not found
        """.trimIndent()

        val result = DiagnosticParser.parse(raw, projectRoot)

        assertThat(result).hasSize(4)

        assertThat(result[0].severity).isEqualTo(DiagnosticSeverity.ERROR)
        assertThat(result[0].line).isEqualTo(14)
        assertThat(result[0].column).isEqualTo(9)
        assertThat(result[0].filePath).isEqualTo(File(projectRoot, "src/main.cpp").canonicalPath)
        assertThat(result[0].message).isEqualTo("expected ';' after expression")

        assertThat(result[1].severity).isEqualTo(DiagnosticSeverity.WARNING)
        assertThat(result[1].line).isEqualTo(8)
        assertThat(result[1].column).isEqualTo(5)

        assertThat(result[2].severity).isEqualTo(DiagnosticSeverity.NOTE)
        assertThat(result[2].line).isEqualTo(3)

        assertThat(result[3].severity).isEqualTo(DiagnosticSeverity.ERROR)
        assertThat(result[3].message).contains("missing.hpp")
    }

    @Test
    fun parsesLldLinkerErrors() {
        val projectRoot = tempFolder.newFolder("link-proj")
        val raw = "ld.lld: error: undefined symbol: roicpp::greet(std::string const&)"

        val result = DiagnosticParser.parse(raw, projectRoot)

        assertThat(result).hasSize(1)
        assertThat(result[0].severity).isEqualTo(DiagnosticSeverity.ERROR)
        assertThat(result[0].message).contains("undefined symbol")
    }
}
