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
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Embedded loopback-only (127.0.0.1) HTTP/1.1 dev server for live on-device app preview.
 * Routes every project strictly by ID at /p/<projectId>/<path> so switching or creating
 * projects can NEVER race or render a stale project's HTML.
 */
class LocalPreviewServer(private val workspaceRoot: File) {
    private val running = AtomicBoolean(false)
    private val starting = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    @Volatile
    var boundPort: Int = 0
        private set

    fun isRunning(): Boolean = running.get() && boundPort > 0

    fun getBaseUrl(): String = if (boundPort > 0) "http://127.0.0.1:$boundPort" else ""

    fun getProjectPreviewUrl(projectId: String, entryRelPath: String?, reloadNonce: Int): String {
        if (boundPort <= 0 || projectId.isBlank()) return ""
        val encodedId = URLEncoder.encode(projectId, "UTF-8").replace("+", "%20")
        val cleanEntry = entryRelPath?.trimStart('/').orEmpty().ifEmpty { "preview/index.html" }
        return "http://127.0.0.1:$boundPort/p/$encodedId/$cleanEntry?v=$reloadNonce"
    }

    fun startAsync(preferredPort: Int = 4173, onReady: ((String) -> Unit)? = null) {
        if (isRunning()) {
            onReady?.invoke(getBaseUrl())
            return
        }
        if (!starting.compareAndSet(false, true)) return
        Thread {
            try {
                val ok = startBlocking(preferredPort)
                if (ok) onReady?.invoke(getBaseUrl())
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
                val decodedPath = runCatching { URLDecoder.decode(rawTarget, "UTF-8") }.getOrDefault(rawTarget)

                // Expected format: /p/<projectId>/<relPath>
                if (!decodedPath.startsWith("/p/")) {
                    sendText(
                        out,
                        200,
                        "OK",
                        "text/html; charset=utf-8",
                        buildPlaceholderHtml("DEVX Local Preview Server", "Running on http://127.0.0.1:$boundPort — open a project in Build Studio.")
                    )
                    return
                }

                val afterPrefix = decodedPath.removePrefix("/p/")
                val slashIdx = afterPrefix.indexOf('/')
                val projectId = (if (slashIdx >= 0) afterPrefix.substring(0, slashIdx) else afterPrefix)
                    .replace(Regex("[^a-zA-Z0-9._-]"), "")
                val relPath = if (slashIdx >= 0) afterPrefix.substring(slashIdx + 1) else ""

                val projectDir = safeChild(workspaceRoot.canonicalFile, projectId)
                if (projectDir == null || !projectDir.exists() || !projectDir.isDirectory) {
                    sendText(out, 404, "Not Found", "text/plain; charset=utf-8", "Project not found: $projectId")
                    return
                }

                val resolvedFile = resolveRequestedFile(projectDir, relPath)
                if (resolvedFile == null) {
                    sendText(
                        out,
                        404,
                        "Not Found",
                        "text/html; charset=utf-8",
                        buildPlaceholderHtml(projectId, "File not found: ${relPath.ifBlank { "preview/index.html" }}")
                    )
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

    private fun resolveRequestedFile(projectDir: File, relPath: String): File? {
        val rootCanon = projectDir.canonicalFile
        val cleanRel = relPath.trimStart('/')

        if (cleanRel.isEmpty()) {
            val candidates = listOf("preview/index.html", "dist/index.html", "index.html", "public/index.html", "web/index.html")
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

        // Also check inside preview/ subfolder for relative assets like /style.css
        val inPreview = safeChild(rootCanon, "preview/$cleanRel")
        if (inPreview != null && inPreview.exists() && inPreview.isFile) return inPreview

        return null
    }

    private fun safeChild(rootCanon: File, relPath: String): File? {
        if (relPath.isBlank() || relPath.contains("..")) return null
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
