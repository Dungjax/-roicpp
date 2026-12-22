package com.dungjax.roicpp.pty

import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class MeasuredProcessResult(
    val exitCode: Int,
    val termSignal: Int,
    val wallTimeMs: Long,
    val cpuTimeMs: Long,
    val peakRssKb: Long,
    val timedOut: Boolean
) {
    val isPhantomKilled: Boolean
        get() = termSignal == 9 && !timedOut
}

class PtyProcess internal constructor(
    val pid: Int,
    private val masterFd: Int
) : Closeable {

    private val pfd: ParcelFileDescriptor = ParcelFileDescriptor.adoptFd(masterFd)
    val inputStream: FileInputStream = FileInputStream(pfd.fileDescriptor)
    val outputStream: FileOutputStream = FileOutputStream(pfd.fileDescriptor)

    @Volatile
    private var closed: Boolean = false

    fun resize(rows: Int, cols: Int) {
        if (!closed) {
            NativePty.resize(pfd.fd, rows, cols)
        }
    }

    fun sendInterrupt() {
        NativePty.sendSignal(pid, SIGINT)
    }

    fun terminate() {
        NativePty.sendSignal(pid, SIGTERM)
    }

    fun kill() {
        NativePty.sendSignal(pid, SIGKILL)
    }

    fun waitFor(): Int = NativePty.waitFor(pid)

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { inputStream.close() }
            runCatching { outputStream.close() }
            runCatching { pfd.close() }
        }
    }

    companion object {
        const val SIGINT = 2
        const val SIGKILL = 9
        const val SIGTERM = 15
    }
}

object NativePty {
    @Volatile
    private var libraryLoaded = false

    private fun ensureLoaded() {
        if (!libraryLoaded) {
            synchronized(this) {
                if (!libraryLoaded) {
                    System.loadLibrary("roicpp_pty")
                    libraryLoaded = true
                }
            }
        }
    }

    fun startPtyProcess(
        command: String,
        workingDirectory: File,
        arguments: List<String> = listOf(command),
        environment: Map<String, String> = emptyMap(),
        rows: Int = 24,
        cols: Int = 80
    ): PtyProcess {
        ensureLoaded()
        val envArray = environment.entries.map { "${it.key}=${it.value}" }.toTypedArray()
        val pair = nativeCreatePtyProcess(
            cmd = command,
            cwd = workingDirectory.absolutePath,
            argv = arguments.toTypedArray(),
            envp = envArray,
            rows = rows,
            cols = cols
        ) ?: throw IllegalStateException("Failed to create PTY process for $command")
        return PtyProcess(pid = pair[0], masterFd = pair[1])
    }

    fun resize(masterFd: Int, rows: Int, cols: Int): Int {
        ensureLoaded()
        return nativeResizePty(masterFd, rows, cols)
    }

    fun sendSignal(pid: Int, signal: Int): Int {
        ensureLoaded()
        return nativeSendSignal(pid, signal)
    }

    fun waitFor(pid: Int): Int {
        ensureLoaded()
        return nativeWaitFor(pid)
    }

    fun runMeasuredProcess(
        command: String,
        workingDirectory: File,
        arguments: List<String> = listOf(command),
        environment: Map<String, String> = emptyMap(),
        stdinFile: File? = null,
        stdoutFile: File? = null,
        stderrFile: File? = null,
        timeoutMs: Long = 5_000L,
        memoryLimitKb: Long = 0L
    ): MeasuredProcessResult {
        ensureLoaded()
        val envArray = environment.entries.map { "${it.key}=${it.value}" }.toTypedArray()
        val raw = nativeRunMeasuredProcess(
            cmd = command,
            cwd = workingDirectory.absolutePath,
            argv = arguments.toTypedArray(),
            envp = envArray,
            stdinPath = stdinFile?.absolutePath ?: "",
            stdoutPath = stdoutFile?.absolutePath ?: "",
            stderrPath = stderrFile?.absolutePath ?: "",
            timeoutMs = timeoutMs,
            memoryLimitKb = memoryLimitKb
        ) ?: throw IllegalStateException("Failed to launch measured process for $command")

        return MeasuredProcessResult(
            exitCode = raw[0].toInt(),
            termSignal = raw[1].toInt(),
            wallTimeMs = raw[2],
            cpuTimeMs = raw[3],
            peakRssKb = raw[4],
            timedOut = raw[5] == 1L
        )
    }

    private external fun nativeCreatePtyProcess(
        cmd: String,
        cwd: String,
        argv: Array<String>,
        envp: Array<String>,
        rows: Int,
        cols: Int
    ): IntArray?

    private external fun nativeResizePty(masterFd: Int, rows: Int, cols: Int): Int
    private external fun nativeSendSignal(pid: Int, sig: Int): Int
    private external fun nativeWaitFor(pid: Int): Int
    private external fun nativeCloseFd(fd: Int)

    private external fun nativeRunMeasuredProcess(
        cmd: String,
        cwd: String,
        argv: Array<String>,
        envp: Array<String>,
        stdinPath: String,
        stdoutPath: String,
        stderrPath: String,
        timeoutMs: Long,
        memoryLimitKb: Long
    ): LongArray?
}
