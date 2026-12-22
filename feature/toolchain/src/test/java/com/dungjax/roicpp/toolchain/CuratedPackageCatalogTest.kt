package com.dungjax.roicpp.toolchain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CuratedPackageCatalogTest {

    @Test
    fun mergesRemoteManifestPreservingCmakeSnippets() {
        val remote = listOf(
            ToolchainPackageSpec(
                id = "lib-fmt",
                name = "fmt (Fast Formatting)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "11.2.0",
                sizeBytes = 1_500_000L,
                sha256 = "abc123verified",
                url = "https://github.com/Dungjax/-roicpp/releases/download/v2/roicpp-lib-fmt-arm64-v8a.tar.zst"
            )
        )

        val merged = CuratedPackageCatalog.mergeWithRemoteManifest(remote)
        val fmtItem = merged.first { it.spec.id == "lib-fmt" }

        assertThat(fmtItem.spec.version).isEqualTo("11.2.0")
        assertThat(fmtItem.spec.sha256).isEqualTo("abc123verified")
        assertThat(fmtItem.cmakeSnippet).contains("find_package(fmt REQUIRED)")
        assertThat(merged.map { it.spec.id }).containsAtLeast("core-clang", "cmake-ninja", "git", "lib-nlohmann-json", "lib-catch2")
    }
}
