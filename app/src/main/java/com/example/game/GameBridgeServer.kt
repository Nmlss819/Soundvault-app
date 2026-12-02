package com.example.game

import com.example.data.model.SoundEffectEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

data class GameBridgeState(
    val isRunning: Boolean = false,
    val serverUrl: String = "",
    val port: Int = 8765,
    val triggerCount: Int = 0,
    val lastTriggeredTitle: String? = null,
    val errorMessage: String? = null,
)

/**
 * Lightweight local LAN HTTP server allowing PC games (Steam Overlay, OBS Dock, Discord setup,
 * macro scripts, or another device on the same Wi-Fi) to trigger SoundVault square pads directly.
 */
class GameBridgeServer(
    private val getFavoritesSnapshot: () -> List<SoundEffectEntity>,
    private val onRemotePlaySound: (String) -> String?,
    private val onRemoteStopAll: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var acceptJob: Job? = null
    private var serverSocket: ServerSocket? = null

    private val _state = MutableStateFlow(GameBridgeState())
    val state: StateFlow<GameBridgeState> = _state.asStateFlow()

    fun start(preferredPort: Int = 8765) {
        if (_state.value.isRunning) return
        acceptJob = scope.launch {
            try {
                val socket = runCatching { ServerSocket(preferredPort) }
                    .getOrElse { ServerSocket(0) }
                serverSocket = socket
                val actualPort = socket.localPort
                val ip = findLocalIpv4Address() ?: "127.0.0.1"
                _state.value = GameBridgeState(
                    isRunning = true,
                    serverUrl = "http://$ip:$actualPort",
                    port = actualPort,
                )

                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isRunning = false,
                        errorMessage = "Bridge stopped: ${e.localizedMessage ?: "Socket error"}",
                    )
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = GameBridgeState(isRunning = false)
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val pathPart = requestLine.split(" ").getOrNull(1) ?: "/"
            val path = pathPart.substringBefore("?")
            val query = pathPart.substringAfter("?", "")

            when {
                path == "/play" -> {
                    val idParam = query.split("&")
                        .firstOrNull { it.startsWith("id=") }
                        ?.substringAfter("id=")
                        ?.let { URLDecoder.decode(it, "UTF-8") }
                        .orEmpty()
                    val playedTitle = onRemotePlaySound(idParam)
                    if (playedTitle != null) {
                        _state.update {
                            it.copy(
                                triggerCount = it.triggerCount + 1,
                                lastTriggeredTitle = playedTitle,
                            )
                        }
                        writeResponse(socket, "200 OK", "application/json", """{"ok":true,"played":"${escapeJson(playedTitle)}"}""")
                    } else {
                        writeResponse(socket, "404 Not Found", "application/json", """{"ok":false,"error":"Sound not found"}""")
                    }
                }

                path == "/stop" -> {
                    onRemoteStopAll()
                    writeResponse(socket, "200 OK", "application/json", """{"ok":true,"stopped":true}""")
                }

                path == "/sounds" -> {
                    val jsonArr = JSONArray()
                    getFavoritesSnapshot().forEach { s ->
                        jsonArr.put(
                            JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("category", s.category)
                                put("format", s.format)
                            },
                        )
                    }
                    writeResponse(socket, "200 OK", "application/json", jsonArr.toString())
                }

                else -> {
                    writeResponse(socket, "200 OK", "text/html; charset=utf-8", buildWebRemoteHtml())
                }
            }
        }
    }

    private fun buildWebRemoteHtml(): String {
        val sounds = getFavoritesSnapshot()
        val buttonsHtml = sounds.joinToString("\n") { s ->
            val safeId = escapeHtml(s.id)
            val safeTitle = escapeHtml(s.title)
            val safeFmt = escapeHtml(s.format)
            """<button class="pad" onclick="trigger('$safeId')"><span class="t">$safeTitle</span><span class="f">$safeFmt</span></button>"""
        }
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>SoundVault Game Bridge</title>
              <style>
                body{margin:0;padding:18px;background:#0e1017;color:#f3f4f8;font-family:system-ui,sans-serif}
                header{display:flex;justify-content:space-between;align-items:center;margin-bottom:14px}
                h1{font-size:18px;margin:0}
                .stop{background:#ff4d6d;color:#fff;border:0;padding:10px 14px;border-radius:10px;font-weight:700;cursor:pointer}
                .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(112px,1fr));gap:10px}
                .pad{aspect-ratio:1/1;background:#1e2130;border:1px solid #343a52;border-radius:14px;color:#fff;padding:10px;display:flex;flex-direction:column;justify-content:space-between;align-items:center;cursor:pointer}
                .pad:active{transform:scale(0.96);border-color:#ff6337}
                .t{font-weight:700;font-size:13px;text-align:center}
                .f{font-size:11px;color:#00e5ff;font-family:monospace}
              </style>
            </head>
            <body>
              <header>
                <h1>SoundVault Game Bridge</h1>
                <button class="stop" onclick="fetch('/stop')">STOP ALL</button>
              </header>
              <div class="grid">$buttonsHtml</div>
              <script>
                function trigger(id){fetch('/play?id='+encodeURIComponent(id));}
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun writeResponse(socket: Socket, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8)
        writer.write("HTTP/1.1 $status\r\n")
        writer.write("Content-Type: $contentType\r\n")
        writer.write("Content-Length: ${bytes.size}\r\n")
        writer.write("Access-Control-Allow-Origin: *\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.flush()
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun escapeHtml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun escapeJson(input: String): String = input
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
}
