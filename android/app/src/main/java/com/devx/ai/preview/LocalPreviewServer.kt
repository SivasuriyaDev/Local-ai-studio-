package com.devx.ai.preview

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Embedded loopback-only (127.0.0.1) HTTP/1.1 dev server for live on-device app preview.
 * Always binds sockets strictly on a background thread so it can never throw NetworkOnMainThreadException.
 */
class LocalPreviewServer {
    private val running = AtomicBoolean(false)
    private val starting = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    @Volatile
    var boundPort: Int = 0
        private set

    @Volatile
    var activeProjectDir: File? = null

    @Volatile
    var activeEntryPath: String? = null

    fun isRunning(): Boolean = running.get() && boundPort > 0

    fun getBaseUrl(): String = if (boundPort > 0) "http://127.0.0.1:$boundPort" else ""

    fun getPreviewUrl(entryRelPath: String? = activeEntryPath, reloadNonce: Int = 0): String {
        if (boundPort <= 0) return ""
        val cleanEntry = entryRelPath?.trimStart('/').orEmpty()
        return if (cleanEntry.isNotEmpty()) {
            "http://127.0.0.1:$boundPort/$cleanEntry?v=$reloadNonce"
        } else {
            "http://127.0.0.1:$boundPort/?v=$reloadNonce"
        }
    }

    /**
     * Safe non-blocking starter safe to call from anywhere (including UI lifecycle).
     * Performs all socket binding on a background daemon thread.
     */
    fun startAsync(preferredPort: Int = 4173, onReady: ((String) -> Unit)? = null) {
        if (isRunning()) {
            onReady?.invoke(getBaseUrl())
            return
        }
        if (!starting.compareAndSet(false, true)) return
        Thread {
            try {
                val ok = startBlocking(preferredPort)
                if (ok) {
                    onReady?.invoke(getBaseUrl())
                }
            } catch (_: Throwable) {
                // Never crash app if loopback socket binding is restricted
            } finally {
                starting.set(false)
            }
        }.apply {
            isDaemon = true
            name = "devx-preview-boot"
            start()
        }
    }

    /**
     * Blocking starter — call ONLY from a background IO thread.
     */
    @Synchronized
    fun startBlocking(preferredPort: Int = 4173): Boolean {
        if (running.get() && serverSocket?.isClosed == false && boundPort > 0) return true
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val sock = runCatching { ServerSocket(preferredPort, 50, loopback) }
            .recoverCatching { ServerSocket(0, 50, loopback) }
            .getOrNull() ?: return false

        serverSocket = sock
        boundPort = sock.localPort
        running.set(true)
        workerPool = Executors.newCachedThreadPool()

        acceptThread = Thread {
            while (running.get()) {
                try {
                    val client = sock.accept()
                    workerPool?.execute { handleClient(client) }
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }.apply {
            isDaemon = true
            name = "devx-local-preview-server"
            start()
        }
        return true
    }

    @Synchronized
    fun stop() {
        running.set(false)
        starting.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
        runCatching { workerPool?.shutdownNow() }
        workerPool = null
        acceptThread = null
    }

    private fun handleClient(socket: Socket) {
        runCatching {
            socket.use { client ->
                client.soTimeout = 6000
                val reader = BufferedReader(InputStreamReader(BufferedInputStream(client.getInputStream()), StandardCharsets.UTF_8))
                val out = client.getOutputStream()

                val requestLine = reader.readLine() ?: return
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }

                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    sendText(out, 400, "Bad Request", "text/plain", "Bad Request")
                    return
                }
                val method = parts[0].uppercase()
                if (method != "GET" && method != "HEAD") {
                    sendText(out, 405, "Method Not Allowed", "text/plain", "Method Not Allowed")
                    return
                }

                val rawTarget = parts[1].substringBefore('?').substringBefore('#')
                val decodedPath = runCatching {
                    URLDecoder.decode(rawTarget, "UTF-8")
                }.getOrDefault(rawTarget)

                val rootDir = activeProjectDir
                if (rootDir == null || !rootDir.exists() || !rootDir.isDirectory) {
                    sendText(
                        out,
                        200,
                        "OK",
                        "text/html; charset=utf-8",
                        buildPlaceholderHtml("DEVX AI Preview", "Build or select a project to see your live app here.")
                    )
                    return
                }

                val resolvedFile = resolveRequestedFile(rootDir, decodedPath)
                if (resolvedFile == null) {
                    if (decodedPath == "/" || decodedPath.isBlank()) {
                        sendText(
                            out,
                            200,
                            "OK",
                            "text/html; charset=utf-8",
                            buildPlaceholderHtml(rootDir.name, "No preview/index.html found yet. Tap Generate Preview.")
                        )
                    } else {
                        sendText(out, 404, "Not Found", "text/plain; charset=utf-8", "404 Not Found: $decodedPath")
                    }
                    return
                }

                val mime = guessMimeType(resolvedFile.name)
                val bytes = resolvedFile.readBytes()
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $mime\r\n")
                    append("Content-Length: ${bytes.size}\r\n")
                    append("Cache-Control: no-store, no-cache, must-revalidate, max-age=0\r\n")
                    append("Pragma: no-cache\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(StandardCharsets.UTF_8))
                if (method == "GET") {
                    out.write(bytes)
                }
                out.flush()
            }
        }
    }

    private fun resolveRequestedFile(rootDir: File, decodedPath: String): File? {
        val rootCanon = rootDir.canonicalFile
        val cleanRel = decodedPath.trimStart('/')

        if (cleanRel.isEmpty()) {
            val candidates = listOfNotNull(
                activeEntryPath?.trimStart('/'),
                "preview/index.html",
                "dist/index.html",
                "index.html",
                "public/index.html",
                "web/index.html"
            )
            for (c in candidates) {
                val f = safeChild(rootCanon, c)
                if (f != null && f.exists() && f.isFile) return f
            }
            return null
        }

        val direct = safeChild(rootCanon, cleanRel)
        if (direct != null && direct.exists()) {
            if (direct.isFile) return direct
            if (direct.isDirectory) {
                val idx = File(direct, "index.html")
                if (idx.exists() && idx.isFile) return idx
            }
        }

        val entryParent = activeEntryPath?.substringBeforeLast('/', "")?.trimStart('/').orEmpty()
        if (entryParent.isNotEmpty()) {
            val nested = safeChild(rootCanon, "$entryParent/$cleanRel")
            if (nested != null && nested.exists() && nested.isFile) return nested
        }

        return null
    }

    private fun safeChild(rootCanon: File, relPath: String): File? {
        if (relPath.contains("..")) return null
        return runCatching {
            val candidate = File(rootCanon, relPath).canonicalFile
            if (candidate.path == rootCanon.path || candidate.path.startsWith(rootCanon.path + File.separator)) {
                candidate
            } else {
                null
            }
        }.getOrNull()
    }

    private fun sendText(out: OutputStream, code: Int, status: String, mime: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $mime\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs", "cjs" -> "application/javascript; charset=utf-8"
            "json", "map" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "wasm" -> "application/wasm"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "xml" -> "application/xml; charset=utf-8"
            else -> "text/plain; charset=utf-8"
        }
    }

    private fun buildPlaceholderHtml(title: String, message: String): String = """<!doctype html>
<html lang="en">
<head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
<style>
  body{margin:0;min-height:100vh;background:#131314;color:#e3e3e3;font-family:system-ui,sans-serif;display:flex;align-items:center;justify-content:center;padding:24px}
  .box{max-width:340px;background:#1e1f20;border:1px solid #2e3033;border-radius:16px;padding:20px;text-align:center}
  h2{margin:0 0 8px;font-size:16px;color:#fff}
  p{margin:0;font-size:13px;color:#9aa0a6;line-height:1.5}
</style></head>
<body><div class="box"><h2>$title</h2><p>$message</p></div></body></html>"""
}
