package com.dungjax.roicpp.workspace.git

data class GitFileChange(
    val path: String,
    val indexStatus: Char,
    val worktreeStatus: Char
) {
    val isUntracked: Boolean get() = indexStatus == '?' && worktreeStatus == '?'
    val isStaged: Boolean get() = !isUntracked && indexStatus != '.'
    val isUnstaged: Boolean get() = !isUntracked && worktreeStatus != '.'
}

data class GitStatusSnapshot(
    val isGitRepo: Boolean = false,
    val gitAvailable: Boolean = true,
    val branch: String = "HEAD",
    val upstream: String? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
    val staged: List<GitFileChange> = emptyList(),
    val unstaged: List<GitFileChange> = emptyList(),
    val untracked: List<GitFileChange> = emptyList(),
    val errorMessage: String? = null
)

data class GitCommitEntry(
    val fullHash: String,
    val shortHash: String,
    val author: String,
    val relativeDate: String,
    val subject: String
)

data class GitBranchEntry(
    val name: String,
    val isCurrent: Boolean
)

enum class DiffLineKind {
    HEADER,
    HUNK,
    ADDED,
    REMOVED,
    CONTEXT
}

data class DiffLine(
    val kind: DiffLineKind,
    val text: String
)

object GitOutputParser {

    /**
     * Parses `git status --porcelain=v2 --branch`.
     */
    fun parsePorcelainV2Status(raw: String): GitStatusSnapshot {
        var branch = "HEAD"
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val staged = mutableListOf<GitFileChange>()
        val unstaged = mutableListOf<GitFileChange>()
        val untracked = mutableListOf<GitFileChange>()

        raw.lineSequence().forEach { line ->
            when {
                line.startsWith("# branch.head ") -> {
                    branch = line.removePrefix("# branch.head ").trim()
                }

                line.startsWith("# branch.upstream ") -> {
                    upstream = line.removePrefix("# branch.upstream ").trim()
                }

                line.startsWith("# branch.ab ") -> {
                    val parts = line.removePrefix("# branch.ab ").trim().split(" ")
                    ahead = parts.getOrNull(0)?.removePrefix("+")?.toIntOrNull() ?: 0
                    behind = parts.getOrNull(1)?.removePrefix("-")?.toIntOrNull() ?: 0
                }

                line.startsWith("? ") -> {
                    val path = line.removePrefix("? ").trim()
                    untracked += GitFileChange(path = path, indexStatus = '?', worktreeStatus = '?')
                }

                line.startsWith("1 ") -> {
                    // Format: 1 <XY> <sub> <mH> <mI> <mW> <hH> <hI> <path>
                    val tokens = line.split(" ", limit = 9)
                    if (tokens.size == 9) {
                        val xy = tokens[1]
                        val path = tokens[8]
                        val x = xy.getOrElse(0) { '.' }
                        val y = xy.getOrElse(1) { '.' }
                        val change = GitFileChange(path = path, indexStatus = x, worktreeStatus = y)
                        if (change.isStaged) staged += change
                        if (change.isUnstaged) unstaged += change
                    }
                }

                line.startsWith("2 ") -> {
                    // Format: 2 <XY> <sub> <mH> <mI> <mW> <hH> <hI> <Xscore> <path>\t<origPath>
                    val tokens = line.split(" ", limit = 10)
                    if (tokens.size == 10) {
                        val xy = tokens[1]
                        val path = tokens[9].substringBefore('\t')
                        val x = xy.getOrElse(0) { '.' }
                        val y = xy.getOrElse(1) { '.' }
                        val change = GitFileChange(path = path, indexStatus = x, worktreeStatus = y)
                        if (change.isStaged) staged += change
                        if (change.isUnstaged) unstaged += change
                    }
                }

                line.startsWith("u ") -> {
                    // Unmerged entry: u <XY> <sub> <m1> <m2> <m3> <mW> <h1> <h2> <h3> <path>
                    val tokens = line.split(" ", limit = 11)
                    if (tokens.size == 11) {
                        val xy = tokens[1]
                        val change = GitFileChange(
                            path = tokens[10],
                            indexStatus = xy.getOrElse(0) { 'U' },
                            worktreeStatus = xy.getOrElse(1) { 'U' }
                        )
                        unstaged += change
                    }
                }
            }
        }

        return GitStatusSnapshot(
            isGitRepo = true,
            gitAvailable = true,
            branch = branch,
            upstream = upstream,
            ahead = ahead,
            behind = behind,
            staged = staged,
            unstaged = unstaged,
            untracked = untracked
        )
    }

    /**
     * Parses `git log --format=%H%x1f%h%x1f%an%x1f%ar%x1f%s`.
     */
    fun parseLog(raw: String): List<GitCommitEntry> {
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\u001F')
                if (parts.size < 5) null
                else GitCommitEntry(
                    fullHash = parts[0],
                    shortHash = parts[1],
                    author = parts[2],
                    relativeDate = parts[3],
                    subject = parts[4]
                )
            }
            .toList()
    }

    /**
     * Parses `git branch --format=%(HEAD)%09%(refname:short)`.
     */
    fun parseBranches(raw: String): List<GitBranchEntry> {
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 2) null
                else GitBranchEntry(
                    name = parts[1].trim(),
                    isCurrent = parts[0].trim() == "*"
                )
            }
            .toList()
    }

    fun parseUnifiedDiff(rawDiff: String): List<DiffLine> {
        if (rawDiff.isBlank()) return emptyList()
        return rawDiff.lineSequence().map { line ->
            val kind = when {
                line.startsWith("diff --git") ||
                    line.startsWith("index ") ||
                    line.startsWith("--- ") ||
                    line.startsWith("+++ ") -> DiffLineKind.HEADER

                line.startsWith("@@") -> DiffLineKind.HUNK
                line.startsWith("+") -> DiffLineKind.ADDED
                line.startsWith("-") -> DiffLineKind.REMOVED
                else -> DiffLineKind.CONTEXT
            }
            DiffLine(kind = kind, text = line)
        }.toList()
    }
}
