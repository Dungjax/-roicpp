package com.dungjax.roicpp.toolchain

data class CuratedPackageItem(
    val spec: ToolchainPackageSpec,
    val cmakeSnippet: String? = null,
    val termuxPackage: String? = null
)

/**
 * Curated catalog of ARM64 toolchain components and real C++ libraries.
 * Libraries with [termuxPackage] install directly from Termux's aarch64 APT repository
 * with automatic dependency resolution and SHA-256 verification.
 */
object CuratedPackageCatalog {

    private const val DEFAULT_RELEASE_BASE =
        "https://github.com/Dungjax/-roicpp/releases/latest/download"

    val defaultEntries: List<CuratedPackageItem> = listOf(
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "core-clang",
                name = "Clang/LLVM C++23 Core",
                description = "clang, clang++, clangd, clang-format, lld, llvm-ar, libc++, Bionic sysroot, make, sh",
                category = ToolchainPackageCategory.CORE,
                required = true,
                version = "21.1.8-3",
                sizeBytes = 114_742_712L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-core-clang-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "cmake-ninja",
                name = "CMake + Ninja",
                description = "CMake 4.5 + Ninja build generator with compile_commands.json",
                category = ToolchainPackageCategory.BUILD_TOOL,
                version = "4.5.2",
                sizeBytes = 23_393_384L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-cmake-ninja-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "git",
                name = "Git CLI + TLS",
                description = "Full Git CLI with curl, OpenSSL, and CA certs for HTTPS PAT remotes",
                category = ToolchainPackageCategory.VCS,
                version = "2.98.0",
                sizeBytes = 15_432_545L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-git-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "lldb-dap",
                name = "LLDB Debug Adapter",
                description = "Visual C++ debugging via Debug Adapter Protocol (DAP)",
                category = ToolchainPackageCategory.DEBUGGER,
                version = "21.1.8-3",
                sizeBytes = 23_124_178L,
                sha256 = "",
                url = "$DEFAULT_RELEASE_BASE/roicpp-lldb-dap-arm64-v8a.tar.zst"
            )
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:fmt",
                name = "fmt (Fast Formatting)",
                description = "Modern C++ formatting library ({fmt}) from Termux ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(fmt REQUIRED)\ntarget_link_libraries(app PRIVATE fmt::fmt)",
            termuxPackage = "fmt"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:nlohmann-json",
                name = "nlohmann/json",
                description = "JSON for Modern C++ (header-only + CMake config)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(nlohmann_json REQUIRED)\ntarget_link_libraries(app PRIVATE nlohmann_json::nlohmann_json)",
            termuxPackage = "nlohmann-json"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:catch2",
                name = "Catch2 Unit Testing",
                description = "Modern C++ unit testing framework for ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(Catch2 REQUIRED)\ntarget_link_libraries(unit_tests PRIVATE Catch2::Catch2WithMain)",
            termuxPackage = "catch2"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:eigen",
                name = "Eigen3 Linear Algebra",
                description = "Matrices, vectors, and numerical solvers (header-only)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(Eigen3 REQUIRED)\ntarget_link_libraries(app PRIVATE Eigen3::Eigen)",
            termuxPackage = "eigen"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:boost-headers",
                name = "Boost C++ Headers",
                description = "Header-only Boost libraries (Asio, Beast, Spirit, Multiprecision...)",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(Boost REQUIRED)\ntarget_link_libraries(app PRIVATE Boost::headers)",
            termuxPackage = "boost-headers"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:libsqlite",
                name = "SQLite3 C/C++",
                description = "Embedded SQL database engine with headers & shared library",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(SQLite3 REQUIRED)\ntarget_link_libraries(app PRIVATE SQLite::SQLite3)",
            termuxPackage = "libsqlite"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:openssl",
                name = "OpenSSL (libcrypto/libssl)",
                description = "TLS/SSL & cryptography library for ARM64",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(OpenSSL REQUIRED)\ntarget_link_libraries(app PRIVATE OpenSSL::SSL OpenSSL::Crypto)",
            termuxPackage = "openssl"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:googletest",
                name = "GoogleTest (gtest)",
                description = "Google C++ testing and mocking framework",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(GTest REQUIRED)\ntarget_link_libraries(unit_tests PRIVATE GTest::gtest_main)",
            termuxPackage = "googletest"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:spdlog",
                name = "spdlog (Fast Logging)",
                description = "Very fast header-only/compiled C++ logging library",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(spdlog REQUIRED)\ntarget_link_libraries(app PRIVATE spdlog::spdlog)",
            termuxPackage = "spdlog"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:libcurl",
                name = "libcurl (HTTP/HTTPS)",
                description = "Client-side URL transfer library for C/C++ networking",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(CURL REQUIRED)\ntarget_link_libraries(app PRIVATE CURL::libcurl)",
            termuxPackage = "libcurl"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:vulkan-headers",
                name = "Vulkan Headers",
                description = "Khronos Vulkan C/C++ API headers for graphics development",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(Vulkan REQUIRED)\ntarget_link_libraries(app PRIVATE Vulkan::Vulkan)",
            termuxPackage = "vulkan-headers"
        ),
        CuratedPackageItem(
            spec = ToolchainPackageSpec(
                id = "termux:libpng",
                name = "libpng (PNG Images)",
                description = "Official PNG reference library for image decoding/encoding",
                category = ToolchainPackageCategory.LIBRARY,
                version = "apt",
                sizeBytes = 0L,
                sha256 = "",
                url = ""
            ),
            cmakeSnippet = "find_package(PNG REQUIRED)\ntarget_link_libraries(app PRIVATE PNG::PNG)",
            termuxPackage = "libpng"
        )
    )

    /**
     * Merges live remote manifest entries with curated catalog metadata (preserving CMake snippets
     * and Termux mappings while preferring verified SHA-256 and URLs from the fetched manifest).
     */
    fun mergeWithRemoteManifest(remoteSpecs: List<ToolchainPackageSpec>): List<CuratedPackageItem> {
        val byId = defaultEntries.associateBy { it.spec.id }.toMutableMap()
        for (remote in remoteSpecs) {
            val existing = byId[remote.id]
            byId[remote.id] = CuratedPackageItem(
                spec = remote,
                cmakeSnippet = existing?.cmakeSnippet,
                termuxPackage = existing?.termuxPackage
            )
        }
        return byId.values.toList()
    }
}
