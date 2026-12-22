package com.dungjax.roicpp.debugger

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File

class DapProtocolTest {

    @Test
    fun buildsLaunchArgsForInteractivePtyAndTestCaseRedirect() {
        val binary = File("/data/data/com.dungjax.roicpp/cache/builds/demo/app")
        val cwd = File("/data/data/com.dungjax.roicpp/files/projects/demo")

        val ptyLaunch = DapProtocol.buildLaunchArgs(
            program = binary,
            workingDir = cwd,
            programArgs = listOf("--verbose"),
            env = mapOf("FOO" to "bar"),
            ioMode = DebugIoMode.InteractivePty
        )
        assertThat(ptyLaunch["console"]?.jsonPrimitive?.content).isEqualTo("integratedTerminal")
        assertThat(ptyLaunch["args"]?.jsonArray?.map { it.jsonPrimitive.content }).containsExactly("--verbose")
        assertThat(ptyLaunch["env"]?.jsonArray?.map { it.jsonPrimitive.content }).containsExactly("FOO=bar")

        val inputFile = File(cwd, ".roicpp/tests/app/01.in")
        val fileLaunch = DapProtocol.buildLaunchArgs(
            program = binary,
            workingDir = cwd,
            programArgs = emptyList(),
            env = emptyMap(),
            ioMode = DebugIoMode.TestCaseInput("01", inputFile)
        )
        val stdio = fileLaunch["stdio"]?.jsonArray
        assertThat(stdio).hasSize(3)
        assertThat(stdio!![0].jsonPrimitive.content).isEqualTo(inputFile.absolutePath)
    }

    @Test
    fun buildsSetBreakpointsExcludingDisabledAndIncludingConditions() {
        val bps = listOf(
            BreakpointSpec("/tmp/main.cpp", line = 10, condition = "", enabled = true),
            BreakpointSpec("/tmp/main.cpp", line = 15, condition = "i == 5", enabled = true),
            BreakpointSpec("/tmp/main.cpp", line = 20, condition = "x > 0", enabled = false)
        )

        val args = DapProtocol.buildSetBreakpointsArgs("/tmp/main.cpp", bps)
        val list = args["breakpoints"]!!.jsonArray

        assertThat(list).hasSize(2)
        assertThat(list[0].jsonObject["line"]?.jsonPrimitive?.content).isEqualTo("10")
        assertThat(list[0].jsonObject.containsKey("condition")).isFalse()
        assertThat(list[1].jsonObject["line"]?.jsonPrimitive?.content).isEqualTo("15")
        assertThat(list[1].jsonObject["condition"]?.jsonPrimitive?.content).isEqualTo("i == 5")
    }

    @Test
    fun parsesStackFramesScopesVariablesAndRunInTerminal() {
        val framesBody = DapProtocol.parseJsonObject(
            """
            {
              "stackFrames": [
                {
                  "id": 1001,
                  "name": "solve()",
                  "source": {"path": "/tmp/main.cpp"},
                  "line": 22,
                  "column": 5
                }
              ]
            }
            """.trimIndent()
        )
        val frames = DapProtocol.parseStackFrames(framesBody)
        assertThat(frames).containsExactly(
            DebugStackFrame(1001, "solve()", "/tmp/main.cpp", 22, 5)
        )

        val scopesBody = DapProtocol.parseJsonObject(
            """{"scopes":[{"name":"Locals","variablesReference":7,"expensive":false}]}"""
        )
        val scopes = DapProtocol.parseScopes(scopesBody)
        assertThat(scopes).containsExactly(DebugScope("Locals", 7, false))

        val varsBody = DapProtocol.parseJsonObject(
            """{"variables":[{"name":"nums","value":"size=3","type":"std::vector<int>","variablesReference":99}]}"""
        )
        val vars = DapProtocol.parseVariables(varsBody)
        assertThat(vars).hasSize(1)
        assertThat(vars[0].hasChildren).isTrue()
        assertThat(vars[0].type).isEqualTo("std::vector<int>")

        val runInTermArgs = DapProtocol.parseJsonObject(
            """{"args":["/tmp/app","--fast"],"cwd":"/tmp","env":{"MODE":"DBG"}}"""
        )
        val parsed = DapProtocol.parseRunInTerminalCommand(runInTermArgs)
        assertThat(parsed?.first).containsExactly("/tmp/app", "--fast").inOrder()
        assertThat(parsed?.second).isEqualTo("/tmp")
        assertThat(parsed?.third).containsEntry("MODE", "DBG")
    }

    @Test
    fun parsesVerifiedBreakpointsAndEvaluate() {
        val bpBody = DapProtocol.parseJsonObject(
            """{"breakpoints":[{"line":10,"verified":true},{"line":99,"verified":false}]}"""
        )
        assertThat(DapProtocol.parseVerifiedBreakpoints(bpBody)).containsExactly(
            10 to true,
            99 to false
        ).inOrder()

        val evalBody = DapProtocol.parseJsonObject(
            """{"result":"42","type":"int"}"""
        )
        assertThat(DapProtocol.parseEvaluate(evalBody)).isEqualTo("42" to "int")
    }
}
