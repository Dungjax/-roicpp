package com.dungjax.roicpp.toolchain

data class CuratedPackageItem(
    val spec: ToolchainPackageSpec,
    val cmakeSnippet: String? = null
)

/**
 * Curated catalog of ARM64 toolchain components and prebuilt C++ libraries
 * installed under $PREFIX/local (automatically discovered via CMAKE_PREFIX_PATH & PKG_CONFIG_PATH).
 */
object CuratedPackageCatalog {

    private const val DEFAULT_RELEASE_BASE =
        "https://github.com/Dungjax/-roicpp/releases/latest/download"

    val defaultEntries: List<CuratedPackageItem> = listOf(
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "core-clang",
                name = "Clang/LLVM C++23 Core",
                description = "clang, clang++, lld, llvm-ar, libc++, Bionic sysroot, make, sh",
                category = ToolchainPackageCategory.CORE,
                required = true,
                version = "19.1.7",
                sizeBytes = 98_500_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-core-clang-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "cmake-ninja",
                name = "CMake + Ninja",
                description = "CMake 3.31 + Ninja build generator with compile_commands.json",
                category = ToolchainPackageCategory.BUILD_TOOL,
                version = "3.31.4",
                sizeBytes = 22_000_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-cmake-ninja-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "git",
                name = "Git CLI + OpenSSH",
                description = "Full Git CLI and ssh-keygen/ssh for HTTPS PAT & SSH remotes",
                category = ToolchainPackageCategory.VCS,
                version = "2.47.1",
                sizeBytes = 15_500_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-git-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "clangd",
                name = "clangd Language Server",
                description = "Real-time C++ code completion, diagnostics, hover & go-to-definition",
                category = ToolchainPackageCategory.LSP,
                version = "19.1.7",
                sizeBytes = 32_000_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-clangd-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lldb-dap",
                name = "LLDB Debug Adapter",
                description = "Visual C++ debugging via Debug Adapter Protocol (DAP)",
                category = ToolchainPackageCategory.DEBUGGER,
                version = "19.1.7",
                sizeBytes = 44_000_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lldb-dap-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-fmt",
                name = "fmt (Fast Formatting)",
                description = "Modern C++ formatting library ({fmt}) prebuilt for ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "11.1.1",
                sizeBytes = 1_400_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-fmt-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(fmt REQUIRED)\ntarget_link_libraries(app PRIVATE fmt::fmt)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-nlohmann-json",
                name = "nlohmann/json",
                description = "JSON for Modern C++ (header-only + CMake config)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "3.11.3",
                sizeBytes = 900_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-nlohmann-json-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(nlohmann_json REQUIRED)\ntarget_link_libraries(app PRIVATE nlohmann_json::nlohmann_json)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-catch2",
                name = "Catch2 Unit Testing",
                description = "Modern C++ test framework v3 prebuilt for ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "3.7.1",
                sizeBytes = 3_800_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-catch2-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(Catch2 3 REQUIRED)\ntarget_link_libraries(unit_tests PRIVATE Catch2::Catch2WithMain)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-eigen",
                name = "Eigen3 Linear Algebra",
                description = "Matrices, vectors, and numerical solvers (header-only)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "3.4.0",
                sizeBytes = 2_600_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-eigen-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(Eigen3 REQUIRED)\ntarget_link_libraries(app PRIVATE Eigen3::Eigen)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-boost-headers",
                name = "Boost C++ Headers",
                description = "Header-only Boost libraries (Asio, Beast, Spirit, Multiprecision...)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "1.87.0",
                sizeBytes = 24_000_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-boost-headers-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(Boost REQUIRED)\ntarget_link_libraries(app PRIVATE Boost::headers)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-sqlite3",
                name = "SQLite3 C/C++",
                description = "Embedded SQL database engine with pkg-config & CMake config",
                category = ToolchainPackageCategory.LIBRARY,
                version = "3.47.2",
                sizeBytes = 2_200_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-sqlite3-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(SQLite3 REQUIRED)\ntarget_link_libraries(app PRIVATE SQLite::SQLite3)"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lib-openssl",
                name = "OpenSSL 3 (libcrypto/libssl)",
                description = "TLS/SSL & cryptography library prebuilt for ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "3.4.0",
                sizeBytes = 7_500_000L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lib-openssl-arm64-v8a.tar.zst"
            ),
            cmakeSnippet = "find_package(OpenSSL REQUIRED)\ntarget_link_libraries(app PRIVATE OpenSSL::SSL OpenSSL::Crypto)"
        )
    )

    /**
     * Merges live remote manifest entries with curated catalog metadata (preserving CMake snippets
     * while preferring verified SHA-256 and URLs from the fetched manifest).
     */
    fun mergeWithRemoteManifest(remoteSpecs: List<ToolchainPackageSpec>): List<CuratedPackageItem> {
        val byId = defaultEntries.associateBy { it.spec.id }.toMutableMap()
        for (remote in remoteSpecs) {
            val existing = byId[remote.id]
            byId[remote.id] = CuratedPackageItem(
                spec = remote,
                cmakeSnippet = existing?.cmakeSnippet
            )
        }
        return byId.values.toList()
    }
}
