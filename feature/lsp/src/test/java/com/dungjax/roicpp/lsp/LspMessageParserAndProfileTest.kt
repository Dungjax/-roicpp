package com.dungjax.roicpp.lsp

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class LspMessageParserAndProfileTest {

    @Test
    fun parsesPublishDiagnosticsNotification() {
        val params = LspMessageParser.parseJsonObject(
            """
            {
              "uri": "file:///data/data/com.dungjax.roicpp/files/projects/demo/main.cpp",
              "diagnostics": [
                {
                  "range": {"start": {"line": 4, "character": 8}, "end": {"line": 4, "character": 12}},
                  "severity": 1,
                  "source": "clang",
                  "message": "use of undeclared identifier 'foo'"
                },
                {
                  "range": {"start": {"line": 7, "character": 4}, "end": {"line": 7, "character": 5}},
                  "severity": 2,
                  "message": "unused variable 'x'"
                }
              ]
            }
            """.trimIndent()
        )!!

        val (path, diags) = LspMessageParser.parsePublishDiagnostics(params)
        assertThat(path).isEqualTo("/data/data/com.dungjax.roicpp/files/projects/demo/main.cpp")
        assertThat(diags).hasSize(2)
        assertThat(diags[0].severity).isEqualTo(LspDiagnosticSeverity.ERROR)
        assertThat(diags[0].range.start).isEqualTo(LspPosition(4, 8))
        assertThat(diags[1].severity).isEqualTo(LspDiagnosticSeverity.WARNING)
    }

    @Test
    fun parsesCompletionHoverAndDefinitionResponses() {
        val compObj = LspMessageParser.parseJsonObject(
            """
            {
              "isIncomplete": false,
              "items": [
                {"label": "push_back", "detail": "void push_back(const T&)", "kind": 2, "insertText": "push_back("},
                {"label": "size", "detail": "size_t size() const", "kind": 2}
              ]
            }
            """.trimIndent()
        )
        val items = LspMessageParser.parseCompletionResult(compObj)
        assertThat(items).hasSize(2)
        assertThat(items[0].insertText).isEqualTo("push_back(")
        assertThat(items[1].insertText).isEqualTo("size")

        val hoverObj = LspMessageParser.parseJsonObject(
            """
            {
              "contents": {"kind": "markdown", "value": "```cpp\nstd::vector<int>\n```"}
            }
            """.trimIndent()
        )
        val hover = LspMessageParser.parseHoverResult(hoverObj)
        assertThat(hover?.contents).contains("std::vector<int>")

        val defObj = LspMessageParser.parseJsonObject(
            """
            {
              "targetUri": "file:///tmp/greeter.hpp",
              "targetSelectionRange": {"start": {"line": 9, "character": 4}, "end": {"line": 9, "character": 9}}
            }
            """.trimIndent()
        )
        val loc = LspMessageParser.parseDefinitionResult(defObj)
        assertThat(loc).isEqualTo(LspLocation("/tmp/greeter.hpp", line = 10, column = 5))
    }

    @Test
    fun buildsSmartMobileProfileClangdAndClangFormatCommands() {
        val clangdCmd = ClangdLspClient.buildMobileProfileCommand(
            clangdBinary = File("/data/data/com.dungjax.roicpp/files/usr/bin/clangd"),
            compileCommandsDir = File("/data/data/com.dungjax.roicpp/files/projects/demo/build")
        )
        assertThat(clangdCmd).containsAtLeast(
            "--pch-storage=disk",
            "--malloc-trim",
            "--limit-results=50",
            "-j=2",
            "--compile-commands-dir=/data/data/com.dungjax.roicpp/files/projects/demo/build"
        )

        val fmtArgs = ClangFormatRunner.buildFormatArgs(
            clangFormatBinary = File("/data/data/com.dungjax.roicpp/files/usr/bin/clang-format"),
            sourceFile = File("/tmp/main.cpp"),
            fallbackStyle = "LLVM"
        )
        assertThat(fmtArgs).containsExactly(
            "/data/data/com.dungjax.roicpp/files/usr/bin/clang-format",
            "--assume-filename=/tmp/main.cpp",
            "--style=file",
            "--fallback-style=LLVM"
        ).inOrder()
    }
}
