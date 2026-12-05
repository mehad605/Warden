package com.warden.app.feature.websites.service

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal loopback-only (`127.0.0.1`) HTTP server that serves Warden's local
 * "You can't access this site" HTML page directly inside any Android browser.
 *
 * Binds strictly to [InetAddress.getLoopbackAddress] so no external device can ever reach it,
 * consumes zero CPU while idle in `accept()`, and never includes the blocked domain in its URL
 * or HTML body so it cannot re-trigger accessibility scanning.
 */
class LocalBlockPageServer(
    private val preferredPort: Int = DEFAULT_PORT,
) {
    private val running = AtomicBoolean(false)
    private val lock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var workerThread: Thread? = null

    @Volatile
    private var boundPort: Int = UNBOUND_PORT

    /**
     * Ensures the loopback server is listening and returns the local block page URL
     * (`http://127.0.0.1:<port>/blocked`), or `null` if socket binding fails.
     */
    fun ensureStartedAndGetUrl(): String? {
        if (running.get() && boundPort > 0 && serverSocket?.isClosed == false) {
            return formatUrl(boundPort)
        }
        synchronized(lock) {
            if (running.get() && boundPort > 0 && serverSocket?.isClosed == false) {
                return formatUrl(boundPort)
            }
            val socket = bindLoopbackSocket() ?: return null
            serverSocket = socket
            boundPort = socket.localPort
            running.set(true)
            val thread =
                Thread({ acceptLoop(socket) }, THREAD_NAME).apply {
                    isDaemon = true
                    start()
                }
            workerThread = thread
            return formatUrl(boundPort)
        }
    }

    /** Stops the loopback server and releases the listening socket cleanly. */
    fun stop() {
        synchronized(lock) {
            running.set(false)
            boundPort = UNBOUND_PORT
            try {
                serverSocket?.close()
            } catch (_: IOException) {
                // Socket already closed during shutdown.
            }
            serverSocket = null
            workerThread?.interrupt()
            workerThread = null
        }
    }

    private fun bindLoopbackSocket(): ServerSocket? {
        val loopback = InetAddress.getLoopbackAddress()
        return try {
            ServerSocket(preferredPort, SOCKET_BACKLOG, loopback)
        } catch (_: IOException) {
            try {
                ServerSocket(EPHEMERAL_PORT, SOCKET_BACKLOG, loopback)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        } catch (_: SecurityException) {
            null
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get() && !socket.isClosed) {
            val client = acceptNextOrNull(socket) ?: break
            handleClient(client)
        }
    }

    private fun acceptNextOrNull(socket: ServerSocket): Socket? =
        try {
            socket.accept()
        } catch (_: SocketException) {
            null
        } catch (_: IOException) {
            null
        }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = CLIENT_TIMEOUT_MS
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))
            val requestLine = reader.readLine().orEmpty()
            val responseBytes =
                if (requestLine.contains(FAVICON_PATH)) {
                    FAVICON_RESPONSE_BYTES
                } else {
                    HTML_RESPONSE_BYTES
                }
            val out = client.getOutputStream()
            out.write(responseBytes)
            out.flush()
        } catch (_: IOException) {
            // Client disconnected before reading full response.
        } finally {
            try {
                client.close()
            } catch (_: IOException) {
                // Ignore close error on already-closed client socket.
            }
        }
    }

    private fun formatUrl(port: Int): String = "http://127.0.0.1:$port$BLOCKED_PATH"

    companion object {
        /** Preferred loopback port so browser refreshes continue rendering cleanly. */
        const val DEFAULT_PORT: Int = 47_391

        private const val UNBOUND_PORT = -1
        private const val EPHEMERAL_PORT = 0
        private const val SOCKET_BACKLOG = 8
        private const val CLIENT_TIMEOUT_MS = 2_000
        private const val THREAD_NAME = "warden-local-block-page"
        private const val BLOCKED_PATH = "/blocked"
        private const val FAVICON_PATH = "/favicon.ico"

        private const val BLOCK_PAGE_HTML: String =
            """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="dark">
<title>Site blocked - Warden</title>
<style>
*{box-sizing:border-box;margin:0;padding:0}
body{min-height:100vh;background:#090C16;color:#F4F6FF;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:24px;text-align:center}
.card{width:100%;max-width:420px;background:#12172A;border:1px solid #263052;border-radius:24px;padding:36px 24px}
.icon{width:76px;height:76px;border-radius:999px;background:rgba(255,107,129,.15);display:flex;align-items:center;justify-content:center;margin:0 auto 20px}
h1{font-size:24px;line-height:1.25;font-weight:700;margin-bottom:12px;color:#F4F6FF}
p{font-size:15px;line-height:1.5;color:#9AA6D1}
.foot{margin-top:24px;font-size:12px;color:#606B94}
</style>
</head>
<body>
<main class="card">
<div class="icon" aria-hidden="true">
<svg width="38" height="38" viewBox="0 0 24 24" fill="none" stroke="#FF6B81" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/><line x1="9" y1="9" x2="15" y2="15"/><line x1="15" y1="9" x2="9" y2="15"/></svg>
</div>
<h1>You can&#8217;t access this site</h1>
<p>This website is permanently blocked by Warden. Stay focused on what matters.</p>
</main>
<footer class="foot">Warden Offline Shield &middot; Local Block Page</footer>
</body>
</html>"""

        private val HTML_BODY_BYTES: ByteArray = BLOCK_PAGE_HTML.toByteArray(StandardCharsets.UTF_8)

        private val HTML_RESPONSE_BYTES: ByteArray =
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${HTML_BODY_BYTES.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII) + HTML_BODY_BYTES

        private val FAVICON_RESPONSE_BYTES: ByteArray =
            (
                "HTTP/1.1 204 No Content\r\n" +
                    "Connection: close\r\n\r\n"
            ).toByteArray(StandardCharsets.US_ASCII)
    }
}
