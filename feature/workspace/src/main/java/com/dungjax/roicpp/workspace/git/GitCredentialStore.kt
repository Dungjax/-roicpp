package com.dungjax.roicpp.workspace.git

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.dungjax.roicpp.toolchain.ToolchainPaths
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GitHttpsCredentials(
    val username: String = "",
    val token: String = "",
    val authorName: String = "RoiCpp User",
    val authorEmail: String = "user@roicpp.local"
)

/**
 * Hardware-backed Android Keystore (AES-256-GCM) credential vault for Git HTTPS PAT
 * and local SSH key management under $HOME/.ssh/.
 */
@Singleton
class GitCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val toolchainPaths: ToolchainPaths
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val vaultFile: File
        get() = File(File(context.filesDir, "secure").apply { mkdirs() }, "git_creds.enc")

    val sshDir: File
        get() = File(toolchainPaths.homeDir, ".ssh").apply { mkdirs() }

    val sshPrivateKeyFile: File
        get() = File(sshDir, "id_ed25519")

    val sshPublicKeyFile: File
        get() = File(sshDir, "id_ed25519.pub")

    fun saveHttpsCredentials(creds: GitHttpsCredentials) {
        val plaintext = json.encodeToString(GitHttpsCredentials.serializer(), creds)
            .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)

        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        vaultFile.writeText(encoded)
    }

    fun loadHttpsCredentials(): GitHttpsCredentials {
        if (!vaultFile.exists()) return GitHttpsCredentials()
        return runCatching {
            val parts = vaultFile.readText().trim().split(":")
            if (parts.size != 2) return GitHttpsCredentials()
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString(GitHttpsCredentials.serializer(), plaintext)
        }.getOrElse { GitHttpsCredentials() }
    }

    fun clearHttpsCredentials() {
        vaultFile.delete()
    }

    fun importSshPrivateKey(privateKeyPem: String, publicKey: String = "") {
        sshDir.mkdirs()
        sshPrivateKeyFile.writeText(privateKeyPem.trim() + "\n")
        sshPrivateKeyFile.setReadable(false, false)
        sshPrivateKeyFile.setReadable(true, true)
        sshPrivateKeyFile.setWritable(false, false)
        sshPrivateKeyFile.setWritable(true, true)
        if (publicKey.isNotBlank()) {
            sshPublicKeyFile.writeText(publicKey.trim() + "\n")
        }
    }

    fun readSshPublicKey(): String? {
        return sshPublicKeyFile.takeIf { it.exists() }?.readText()?.trim()
    }

    fun hasSshKey(): Boolean = sshPrivateKeyFile.exists()

    fun buildSshCommand(): String? {
        if (!sshPrivateKeyFile.exists()) return null
        val sshBin = File(toolchainPaths.binDir, "ssh").takeIf { it.exists() }?.absolutePath ?: "ssh"
        return "$sshBin -i ${sshPrivateKeyFile.absolutePath} -o StrictHostKeyChecking=accept-new -o BatchMode=yes"
    }

    /**
     * Creates a short-lived GIT_ASKPASS helper script inside $TMPDIR (owner-only 0700).
     * Caller MUST delete the returned file in a finally block right after git finishes.
     */
    fun createEphemeralAskPassScript(creds: GitHttpsCredentials): File? {
        if (creds.token.isBlank()) return null
        toolchainPaths.ensureBaseDirectories()
        val script = File(toolchainPaths.tmpDir, "askpass-${System.nanoTime()}.sh")
        val shell = toolchainPaths.resolveShellBinary().absolutePath
        val safeUser = escapeSingleQuoted(creds.username.ifBlank { "git" })
        val safeToken = escapeSingleQuoted(creds.token)
        script.writeText(
            """
            #!$shell
            case "$1" in
              *Username*) printf '%s\n' '$safeUser' ;;
              *) printf '%s\n' '$safeToken' ;;
            esac
            """.trimIndent() + "\n"
        )
        script.setReadable(false, false)
        script.setReadable(true, true)
        script.setWritable(false, false)
        script.setWritable(true, true)
        script.setExecutable(false, false)
        script.setExecutable(true, true)
        return script
    }

    private fun escapeSingleQuoted(value: String): String {
        return value.replace("'", "'\"'\"'")
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "roicpp_git_pat_aes256_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}
