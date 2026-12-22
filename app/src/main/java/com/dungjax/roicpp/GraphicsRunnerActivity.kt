package com.dungjax.roicpp

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dungjax.roicpp.core.ui.CopyIconButton
import com.dungjax.roicpp.core.ui.SelectableSection
import com.dungjax.roicpp.core.ui.theme.RoiCppTheme
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Fullscreen in-app 2D graphics & touch host for user-compiled C++ binaries using <roicpp/gfx.hpp>.
 * Shares a double-sized RGBA8888 mmap framebuffer with the native process and exchanges
 * PRESENT / Touch / Quit packets over localhost TCP (works on Android 8-16 without X11/root).
 */
class GraphicsRunnerActivity : ComponentActivity(), SurfaceHolder.Callback {

    companion object {
        private const val EXTRA_BINARY = "binary_path"
        private const val EXTRA_WORK_DIR = "work_dir"
        private const val EXTRA_PREFIX = "prefix_dir"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_FB_WIDTH = "fb_width"
        private const val EXTRA_FB_HEIGHT = "fb_height"

        fun createIntent(
            context: Context,
            binaryPath: String,
            workingDir: String,
            prefixDir: String,
            title: String = "RoiCpp Graphics",
            fbWidth: Int = 720,
            fbHeight: Int = 1280
        ): Intent = Intent(context, GraphicsRunnerActivity::class.java).apply {
            putExtra(EXTRA_BINARY, binaryPath)
            putExtra(EXTRA_WORK_DIR, workingDir)
            putExtra(EXTRA_PREFIX, prefixDir)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_FB_WIDTH, fbWidth)
            putExtra(EXTRA_FB_HEIGHT, fbHeight)
        }
    }

    private val running = AtomicBoolean(true)
    private val eventQueue = LinkedBlockingQueue<ByteArray>(256)

    @Volatile
    private var surfaceHolder: SurfaceHolder? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var childProcess: Process? = null
    private var fbFile: File? = null
    private var mappedFb: MappedByteBuffer? = null
    private var frameBitmap: Bitmap? = null

    private var fbWidth = 720
    private var fbHeight = 1280
    private var fps by mutableIntStateOf(0)
    private var statusBanner by mutableStateOf<String?>(null)
    private var processLog by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val binaryPath = intent.getStringExtra(EXTRA_BINARY).orEmpty()
        val workDirPath = intent.getStringExtra(EXTRA_WORK_DIR).orEmpty()
        val prefixPath = intent.getStringExtra(EXTRA_PREFIX).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "RoiCpp Graphics"
        fbWidth = intent.getIntExtra(EXTRA_FB_WIDTH, 720).coerceIn(160, 1440)
        fbHeight = intent.getIntExtra(EXTRA_FB_HEIGHT, 1280).coerceIn(160, 2560)

        setContent {
            RoiCppTheme(darkTheme = true) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .systemBarsPadding()
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(this@GraphicsRunnerActivity)
                                setOnTouchListener { v, event ->
                                    val type = when (event.actionMasked) {
                                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> 1
                                        MotionEvent.ACTION_MOVE -> 2
                                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> 3
                                        else -> 0
                                    }
                                    if (type != 0 && v.width > 0 && v.height > 0) {
                                        val fx = (event.x / v.width) * fbWidth
                                        val fy = (event.y / v.height) * fbHeight
                                        enqueueEvent(type, fx, fy)
                                    }
                                    true
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Compact top HUD
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SelectableSection {
                                Text(
                                    text = "$title · ${fbWidth}x$fbHeight · $fps FPS",
                                    color = Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.Default.Close, contentDescription = "Close Graphics", tint = Color.White)
                            }
                        }
                    }

                    val banner = statusBanner
                    val log = processLog
                    if (banner != null || log.isNotBlank()) {
                        Surface(
                            color = Color(0xCC1E222A),
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(10.dp),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SelectableSection(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = banner ?: "Output",
                                            color = Color(0xFFE5C07B),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    CopyIconButton(
                                        text = listOfNotNull(banner, log.takeIf { it.isNotBlank() }).joinToString("\n"),
                                        contentDescription = "Copy graphics log"
                                    )
                                }
                                if (log.isNotBlank()) {
                                    SelectableSection {
                                        Text(
                                            text = log.takeLast(1200),
                                            color = Color(0xFFDCDFE4),
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (binaryPath.isBlank() || !File(binaryPath).exists()) {
            statusBanner = "Compiled binary not found: $binaryPath"
            return
        }

        startRunnerSession(binaryPath, workDirPath, prefixPath)
    }

    private fun startRunnerSession(binaryPath: String, workDirPath: String, prefixPath: String) {
        thread(name = "roicpp-gfx-host", isDaemon = true) {
            try {
                val fbBytes = fbWidth.toLong() * fbHeight.toLong() * 4L
                val fb = File(cacheDir, "gfx-fb-${System.currentTimeMillis()}.raw")
                fbFile = fb
                RandomAccessFile(fb, "rw").use { raf ->
                    raf.setLength(fbBytes)
                    mappedFb = raf.channel.map(FileChannel.MapMode.READ_WRITE, 0, fbBytes)
                }
                frameBitmap = Bitmap.createBitmap(fbWidth, fbHeight, Bitmap.Config.ARGB_8888)

                val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
                serverSocket = server
                val port = server.localPort

                val bin = File(binaryPath)
                bin.setExecutable(true, false)
                val workDir = File(workDirPath).takeIf { it.isDirectory } ?: filesDir

                val pb = ProcessBuilder(bin.absolutePath)
                    .directory(workDir)
                    .redirectErrorStream(true)
                val env = pb.environment()
                val libDir = "$prefixPath/lib"
                val localLib = "$prefixPath/local/lib"
                env["PREFIX"] = prefixPath
                env["LD_LIBRARY_PATH"] = "$libDir:$localLib"
                env["TMPDIR"] = cacheDir.absolutePath
                env["ROICPP_GFX_FB"] = fb.absolutePath
                env["ROICPP_GFX_PORT"] = port.toString()
                env["ROICPP_GFX_WIDTH"] = fbWidth.toString()
                env["ROICPP_GFX_HEIGHT"] = fbHeight.toString()

                val proc = pb.start()
                childProcess = proc

                thread(name = "roicpp-gfx-log", isDaemon = true) {
                    val acc = StringBuilder()
                    runCatching {
                        proc.inputStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                if (acc.length < 4000) {
                                    acc.appendLine(line)
                                    val snapshot = acc.toString()
                                    runOnUiThread { processLog = snapshot }
                                }
                            }
                        }
                    }
                    val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
                    if (running.get()) {
                        runOnUiThread {
                            statusBanner = "Process exited (code=$exitCode)"
                        }
                    }
                }

                server.soTimeout = 10_000
                val socket = server.accept()
                clientSocket = socket
                socket.tcpNoDelay = true

                // Outbound touch/quit event pump
                thread(name = "roicpp-gfx-events", isDaemon = true) {
                    val out = DataOutputStream(socket.getOutputStream())
                    while (running.get() && !socket.isClosed) {
                        val evt = eventQueue.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                        val failed = runCatching {
                            out.write(evt)
                            out.flush()
                        }.isFailure
                        if (failed) break
                    }
                }

                val input = DataInputStream(socket.getInputStream())
                val cmdBuf = ByteArray(4)
                var frames = 0
                var fpsStartMs = System.currentTimeMillis()
                while (running.get() && !socket.isClosed) {
                    val ok = runCatching {
                        input.readFully(cmdBuf)
                        true
                    }.getOrDefault(false)
                    if (!ok) break

                    renderCurrentFrame()
                    frames++
                    val now = System.currentTimeMillis()
                    if (now - fpsStartMs >= 1000L) {
                        val measured = frames
                        frames = 0
                        fpsStartMs = now
                        runOnUiThread { fps = measured }
                    }
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    runOnUiThread {
                        statusBanner = "Graphics host error: ${t.message}"
                    }
                }
            }
        }
    }

    private fun renderCurrentFrame() {
        val mapped = mappedFb ?: return
        val bmp = frameBitmap ?: return
        val holder = surfaceHolder ?: return

        mapped.rewind()
        bmp.copyPixelsFromBuffer(mapped)

        var canvas: Canvas? = null
        try {
            canvas = holder.lockCanvas()
            if (canvas != null) {
                val dst = Rect(0, 0, canvas.width, canvas.height)
                canvas.drawBitmap(bmp, null, dst, null)
            }
        } finally {
            if (canvas != null) {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private fun enqueueEvent(type: Int, x: Float, y: Float) {
        val bytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(type)
            .putFloat(x)
            .putFloat(y)
            .array()
        if (!eventQueue.offer(bytes)) {
            eventQueue.poll()
            eventQueue.offer(bytes)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceHolder = holder
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surfaceHolder = holder
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (surfaceHolder == holder) surfaceHolder = null
    }

    override fun onDestroy() {
        running.set(false)
        enqueueEvent(4, 0f, 0f) // Quit
        runCatching { clientSocket?.close() }
        runCatching { serverSocket?.close() }
        runCatching { childProcess?.destroy() }
        runCatching { fbFile?.delete() }
        super.onDestroy()
    }
}
