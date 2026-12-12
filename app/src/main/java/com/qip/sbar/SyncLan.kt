package com.qip.sbar

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.text.format.Formatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.HttpURLConnection
import java.util.UUID
import java.util.concurrent.Executors

class LanSyncServer(private val vm: QipVm, private val port: Int = 0) {
    @Volatile private var socket: ServerSocket? = null
    private val exec = Executors.newCachedThreadPool()
    @Volatile var token: String = UUID.randomUUID().toString().replace("-", "").take(12)
        private set
    @Volatile var running: Boolean = false
        private set
    @Volatile var lastError: String? = null
        private set
    val actualPort: Int get() = socket?.localPort ?: port

    fun start() {
        if (running) return
        try {
            val ss = ServerSocket(port)
            socket = ss
            running = true
            lastError = null
            exec.execute {
                while (running) {
                    try {
                        val s = ss.accept()
                        exec.execute { handle(s) }
                    } catch (_: Exception) {
                        if (running) lastError = "Accept failed"
                    }
                }
            }
        } catch (e: Exception) {
            running = false
            lastError = e.message ?: "Cannot start LAN sync"
        }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
        socket = null
    }

    private fun handle(s: Socket) {
        s.use { sock ->
            runCatching {
                sock.soTimeout = 15000
                val rawIn = sock.getInputStream()
                val headBuf = ByteArrayOutputStream()
                var prev4 = IntArray(4) { -1 }
                while (true) {
                    val b = rawIn.read()
                    if (b == -1) break
                    headBuf.write(b)
                    prev4[0] = prev4[1]; prev4[1] = prev4[2]; prev4[2] = prev4[3]; prev4[3] = b
                    if (prev4[0] == 13 && prev4[1] == 10 && prev4[2] == 13 && prev4[3] == 10) break
                    if (headBuf.size() > 64 * 1024) break
                }
                val headText = headBuf.toString(Charsets.UTF_8.name())
                val lines = headText.split("\r?\n".toRegex())
                val reqLine = lines.firstOrNull()?.trim().orEmpty()
                if (reqLine.isBlank()) return
                val parts = reqLine.split(" ")
                val method = parts.getOrNull(0) ?: ""
                val path = parts.getOrNull(1) ?: "/"
                val headers = mutableMapOf<String, String>()
                lines.drop(1).forEach { line ->
                    val idx = line.indexOf(':')
                    if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
                val len = headers["content-length"]?.toIntOrNull() ?: 0
                val body = if (len > 0) {
                    val buf = ByteArray(len)
                    var read = 0
                    while (read < len) {
                        val n = rawIn.read(buf, read, len - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(buf, 0, read, Charsets.UTF_8)
                } else ""
                val auth = headers["x-baton-token"] ?: ""
                if (auth != token) {
                    write(sock, 403, """{"ok":false,"error":"bad token"}"""); return
                }
                when {
                    method == "GET" && path.startsWith("/ping") -> write(sock, 200, """{"ok":true,"app":"Baton","mode":"lan-sync"}""")
                    method == "GET" && path.startsWith("/export") -> {
                        val payload = kotlinx.coroutines.runBlocking { vm.buildSyncPayload(includeProfile = false, includeLogs = true) }
                        write(sock, 200, payload, "text/plain; charset=utf-8")
                    }
                    method == "POST" && path.startsWith("/import") -> {
                        val preview = kotlinx.coroutines.runBlocking { vm.previewSyncPayload(body) }
                        vm.queueIncomingSync(body, preview.deviceName.ifBlank { "LAN device" })
                        write(sock, 200, """{"ok":true,"result":"${jsonEsc("Received for review in Inbox: ${preview.report.summary()}") }","from":"${jsonEsc(preview.deviceName)}"}""")
                    }
                    method == "POST" && path.startsWith("/preview") -> {
                        val preview = kotlinx.coroutines.runBlocking { vm.previewSyncPayload(body) }
                        val p = JSONObject().apply {
                            put("ok", true)
                            put("deviceName", preview.deviceName)
                            put("sentAt", preview.sentAt)
                            put("summary", preview.report.summary())
                            put("total", preview.report.total())
                        }
                        write(sock, 200, p.toString())
                    }
                    else -> write(sock, 404, """{"ok":false,"error":"not found"}""")
                }
            }
        }
    }

    private fun write(sock: Socket, code: Int, body: String, contentType: String = "application/json; charset=utf-8") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = when (code) { 200 -> "OK"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error" }
        val out = sock.getOutputStream()
        val head = "HTTP/1.1 $code $status\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun jsonEsc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}

object LanSyncClient {
    suspend fun pull(hostUrl: String, token: String): String = withContext(Dispatchers.IO) {
        val base = hostUrl.trim().removeSuffix("/")
        val conn = (URL("$base/export").openConnection() as HttpURLConnection)
        conn.connectTimeout = 8000; conn.readTimeout = 15000
        conn.setRequestProperty("X-Baton-Token", token)
        conn.inputStream.bufferedReader().use { it.readText() }
    }
    suspend fun preview(hostUrl: String, token: String, payload: String): String = withContext(Dispatchers.IO) {
        val base = hostUrl.trim().removeSuffix("/")
        val conn = (URL("$base/preview").openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = 8000; conn.readTimeout = 15000
        conn.setRequestProperty("X-Baton-Token", token)
        conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        conn.inputStream.bufferedReader().use { it.readText() }
    }
    suspend fun push(hostUrl: String, token: String, payload: String): String = withContext(Dispatchers.IO) {
        val base = hostUrl.trim().removeSuffix("/")
        val conn = (URL("$base/import").openConnection() as HttpURLConnection)
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = 8000; conn.readTimeout = 30000
        conn.setRequestProperty("X-Baton-Token", token)
        conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        conn.inputStream.bufferedReader().use { it.readText() }
    }
}

fun buildLanConnectPayload(hostUrl: String, token: String, name: String = ""): String {
    val obj = org.json.JSONObject().apply {
        put("v", 1)
        put("u", hostUrl.trim().removeSuffix("/"))
        put("t", token)
        put("n", name)
    }
    val b64 = android.util.Base64.encodeToString(obj.toString().toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)
    return "BATONLAN1:$b64"
}

fun parseLanConnectPayload(raw: String): Triple<String, String, String>? {
    val s = raw.trim()
    if (!s.startsWith("BATONLAN1:")) return null
    return runCatching {
        val json = String(android.util.Base64.decode(s.removePrefix("BATONLAN1:"), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE), Charsets.UTF_8)
        val o = org.json.JSONObject(json)
        Triple(o.optString("u"), o.optString("t"), o.optString("n"))
    }.getOrNull()?.takeIf { it.first.isNotBlank() && it.second.isNotBlank() }
}

fun localIpAddress(ctx: Context): String {
    // Try wifi
    runCatching {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val ip = wm.connectionInfo?.ipAddress ?: 0
        if (ip != 0) return Formatter.formatIpAddress(ip)
    }
    // Fallback interfaces
    runCatching {
        NetworkInterface.getNetworkInterfaces().toList().forEach { nif ->
            nif.inetAddresses.toList().forEach { addr ->
                if (!addr.isLoopbackAddress && addr is Inet4Address) return addr.hostAddress ?: "127.0.0.1"
            }
        }
    }
    return "127.0.0.1"
}
