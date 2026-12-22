package com.dungjax.roicpp.toolchain

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

data class TermuxPackageEntry(
    val name: String,
    val version: String,
    val sizeBytes: Long,
    val sha256: String,
    val filename: String,
    val depends: List<String>,
    val description: String
)

/**
 * Queries Termux's aarch64 APT repository index directly so users can search and install
 * any of 3,000+ real ARM64 Bionic C/C++ libraries and CLI tools with SHA-256 verification.
 */
object TermuxAptRepository {

    val MIRROR_BASES: List<String> = listOf(
        "https://packages-cf.termux.dev/apt/termux-main",
        "https://packages.termux.dev/apt/termux-main"
    )

    val DEFAULT_SKIP: Set<String> = setOf("termux-tools")

    private const val INDEX_TTL_MS: Long = 24L * 60L * 60L * 1000L

    fun loadOrFetchIndex(
        client: OkHttpClient,
        cacheFile: File,
        forceRefresh: Boolean = false
    ): Map<String, TermuxPackageEntry> {
        val freshEnough = cacheFile.isFile &&
            cacheFile.length() > 10_000L &&
            (System.currentTimeMillis() - cacheFile.lastModified()) < INDEX_TTL_MS

        if (!freshEnough || forceRefresh) {
            cacheFile.parentFile?.mkdirs()
            var lastError: Throwable? = null
            var downloaded = false
            for (base in MIRROR_BASES) {
                val url = "$base/dists/stable/main/binary-aarch64/Packages"
                try {
                    val req = Request.Builder().url(url).build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("HTTP ${resp.code} fetching $url")
                        }
                        val body = resp.body?.string() ?: throw IOException("Empty Packages index from $url")
                        val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                        tmp.writeText(body)
                        tmp.renameTo(cacheFile)
                        downloaded = true
                    }
                    if (downloaded) break
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            if (!downloaded && !cacheFile.isFile) {
                throw IOException(
                    "Unable to fetch Termux ARM64 package index: ${lastError?.message ?: "unknown error"}",
                    lastError
                )
            }
        }

        return parsePackagesIndex(cacheFile.readText(Charsets.UTF_8))
    }

    fun parsePackagesIndex(rawText: String): Map<String, TermuxPackageEntry> {
        val result = LinkedHashMap<String, TermuxPackageEntry>()
        val normalized = rawText.replace("\r\n", "\n")
        for (block in normalized.split("\n\n")) {
            val trimmed = block.trim()
            if (trimmed.isEmpty()) continue
            val fields = HashMap<String, String>()
            var lastKey: String? = null
            for (line in trimmed.lineSequence()) {
                if (line.isEmpty()) continue
                if (line[0].isWhitespace() && lastKey != null) {
                    fields[lastKey] = fields[lastKey].orEmpty() + " " + line.trim()
                } else {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim()
                        val value = line.substring(colon + 1).trim()
                        fields[key] = value
                        lastKey = key
                    }
                }
            }
            val pkgName = fields["Package"] ?: continue
            val filename = fields["Filename"] ?: continue
            result[pkgName] = TermuxPackageEntry(
                name = pkgName,
                version = fields["Version"].orEmpty(),
                sizeBytes = fields["Size"]?.toLongOrNull() ?: 0L,
                sha256 = fields["SHA256"].orEmpty().lowercase(),
                filename = filename,
                depends = parseDepends(fields["Depends"].orEmpty()),
                description = fields["Description"].orEmpty()
            )
        }
        return result
    }

    internal fun parseDepends(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",")
            .mapNotNull { part ->
                val alt = part.substringBefore('|').trim()
                val name = alt.takeWhile { !it.isWhitespace() && it != '(' }.trim()
                name.takeIf { it.isNotEmpty() }
            }
    }

    fun resolveDependencies(
        roots: List<String>,
        index: Map<String, TermuxPackageEntry>,
        alreadyInstalled: Set<String> = emptySet(),
        skip: Set<String> = DEFAULT_SKIP
    ): List<TermuxPackageEntry> {
        val visited = LinkedHashSet<String>()
        val order = ArrayList<TermuxPackageEntry>()

        fun dfs(name: String) {
            if (name in visited || name in skip || name in alreadyInstalled) return
            val entry = index[name] ?: return
            visited.add(name)
            for (dep in entry.depends) {
                dfs(dep)
            }
            order.add(entry)
        }

        for (root in roots) {
            if (root !in index) {
                throw IllegalArgumentException("Package '$root' not found in Termux aarch64 repository.")
            }
            dfs(root)
        }
        return order
    }

    fun search(
        index: Map<String, TermuxPackageEntry>,
        query: String,
        limit: Int = 80
    ): List<TermuxPackageEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            return index.values.take(limit)
        }
        val exact = ArrayList<TermuxPackageEntry>()
        val prefix = ArrayList<TermuxPackageEntry>()
        val substring = ArrayList<TermuxPackageEntry>()

        for (entry in index.values) {
            val lowerName = entry.name.lowercase()
            when {
                lowerName == q -> exact.add(entry)
                lowerName.startsWith(q) -> prefix.add(entry)
                lowerName.contains(q) || entry.description.lowercase().contains(q) -> substring.add(entry)
            }
        }

        return (exact + prefix.sortedBy { it.name } + substring.sortedBy { it.name }).take(limit)
    }
}
