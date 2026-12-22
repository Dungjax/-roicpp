package com.dungjax.roicpp.workspace.git

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GitOutputParserTest {

    @Test
    fun parsesPorcelainV2BranchAndFileChanges() {
        val raw = """
            # branch.oid 1234567890abcdef
            # branch.head main
            # branch.upstream origin/main
            # branch.ab +2 -1
            1 M. N... 100644 100644 100644 aaa bbb src/main.cpp
            1 .M N... 100644 100644 100644 aaa bbb include/greeter.hpp
            1 MM N... 100644 100644 100644 aaa bbb CMakeLists.txt
            ? notes.txt
        """.trimIndent()

        val snapshot = GitOutputParser.parsePorcelainV2Status(raw)

        assertThat(snapshot.isGitRepo).isTrue()
        assertThat(snapshot.branch).isEqualTo("main")
        assertThat(snapshot.upstream).isEqualTo("origin/main")
        assertThat(snapshot.ahead).isEqualTo(2)
        assertThat(snapshot.behind).isEqualTo(1)
        assertThat(snapshot.staged.map { it.path }).containsExactly("src/main.cpp", "CMakeLists.txt")
        assertThat(snapshot.unstaged.map { it.path }).containsExactly("include/greeter.hpp", "CMakeLists.txt")
        assertThat(snapshot.untracked.map { it.path }).containsExactly("notes.txt")
    }

    @Test
    fun parsesGitLogAndBranches() {
        val rawLog = "abcdef1234567890\u001Fabcdef1\u001FDungjax\u001F2 hours ago\u001FAdd CMake support\n"
        val commits = GitOutputParser.parseLog(rawLog)
        assertThat(commits).hasSize(1)
        assertThat(commits[0].shortHash).isEqualTo("abcdef1")
        assertThat(commits[0].subject).isEqualTo("Add CMake support")

        val rawBranches = "*\tmain\n \tfeature/debugger\n"
        val branches = GitOutputParser.parseBranches(rawBranches)
        assertThat(branches).containsExactly(
            GitBranchEntry("main", isCurrent = true),
            GitBranchEntry("feature/debugger", isCurrent = false)
        )
    }

    @Test
    fun parsesUnifiedDiffIntoClassifiedLines() {
        val rawDiff = """
            diff --git a/main.cpp b/main.cpp
            --- a/main.cpp
            +++ b/main.cpp
            @@ -1,3 +1,3 @@
             int main() {
            -    return 1;
            +    return 0;
             }
        """.trimIndent()

        val lines = GitOutputParser.parseUnifiedDiff(rawDiff)
        assertThat(lines.map { it.kind }).containsExactly(
            DiffLineKind.HEADER,
            DiffLineKind.HEADER,
            DiffLineKind.HEADER,
            DiffLineKind.HUNK,
            DiffLineKind.CONTEXT,
            DiffLineKind.REMOVED,
            DiffLineKind.ADDED,
            DiffLineKind.CONTEXT
        ).inOrder()
    }
}
