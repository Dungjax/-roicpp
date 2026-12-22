package com.dungjax.roicpp.toolchain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CuratedPackageCatalogTest {

    @Test
    fun mergesRemoteManifestPreservingCmakeSnippets() {
        val remote = listOf(
            ToolchainPackageSpec(
                id = "termux:fmt",
                name = "fmt (Fast Formatting)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "11.2.0",
                sizeBytes = 1_500_000L,
                sha256 = "abc123verified",
                url = "https://packages-cf.termux.dev/apt/termux-main/pool/main/f/fmt/fmt_11.2.0_aarch64.deb"
            )
        )

        val merged = CuratedPackageCatalog.mergeWithRemoteManifest(remote)
        val fmtItem = merged.first { it.spec.id == "termux:fmt" }

        assertThat(fmtItem.spec.version).isEqualTo("11.2.0")
        assertThat(fmtItem.spec.sha256).isEqualTo("abc123verified")
        assertThat(fmtItem.cmakeSnippet).contains("find_package(fmt REQUIRED)")
        assertThat(fmtItem.termuxPackage).isEqualTo("fmt")
        assertThat(merged.map { it.spec.id }).containsAtLeast(
            "core-clang",
            "cmake-ninja",
            "git",
            "termux:nlohmann-json",
            "termux:catch2"
        )
    }
}
