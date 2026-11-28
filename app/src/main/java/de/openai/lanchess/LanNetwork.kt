package de.openai.lanchess

import android.net.wifi.WifiManager
import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.*
import java.io.*
import java.util.concurrent.atomic.AtomicBoolean

data class DiscoveredHost(val name: String, val ip: String, val status: String)

class LanNetwork {
    companion object { const val PORT = 38471; const val DISCOVERY_PORT = 38472; const val MAGIC = "LAN_CHESS_DISCOVER" }
    private var server: ServerSocket? = null
    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    private var readerThread: Thread? = null
    private var discoveryThread: Thread? = null
    private val running = AtomicBoolean(false)
    @Volatile var peerName: String = ""

    suspend fun startServer(name: String, onPeer: (String)->Unit, onMessage: (Map<String,String>)->Unit) = withContext(Dispatchers.IO) {
        close()
        running.set(true)
        val ss = ServerSocket(PORT)
        server = ss
        Thread {
            try {
                while (running.get()) {
                    val client = ss.accept()
                    socket?.close()
                    socket = client
                    setupStreams(client, onMessage)
                    onPeer(peerName.ifBlank { "Mitspieler" })
                }
            } catch (_: Exception) { }
        }.start()
        Thread {
            val udp = try { DatagramSocket(DISCOVERY_PORT) } catch (_: Exception) { return@Thread }
            udp.broadcast = true
            val buf = ByteArray(512)
            while (running.get()) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    udp.receive(packet)
                    if (String(packet.data, 0, packet.length).trim() == MAGIC) {
                        val response = JSONObject().put("name", name).put("port", PORT).toString().toByteArray()
                        udp.send(DatagramPacket(response, response.size, packet.address, packet.port))
                    }
                } catch (_: Exception) { }
            }
            udp.close()
        }.start()
    }

    suspend fun connect(ip: String, name: String, onMessage: (Map<String,String>)->Unit) = withContext(Dispatchers.IO) {
        require(ip.matches(Regex("""[0-9]{1,3}(\.[0-9]{1,3}){3}"""))) { "Bitte eine gültige IPv4-Adresse eingeben." }
        val s = Socket()
        s.connect(InetSocketAddress(ip, PORT), 5000)
        socket = s
        setupStreams(s, onMessage)
        send(mapOf("type" to "hello", "name" to name))
    }

    private fun setupStreams(s: Socket, onMessage: (Map<String,String>)->Unit) {
        writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
        val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        readerThread = Thread {
            try {
                while (running.get() || !s.isClosed) {
                    val line = reader.readLine() ?: break
                    if (line.length > 8192) continue
                    val obj = JSONObject(line)
                    val map = mutableMapOf<String,String>()
                    obj.keys().forEach { key -> map[key] = obj.optString(key) }
                    if (map["type"] == "welcome") peerName = map["name"] ?: ""
                    onMessage(map)
                }
            } catch (_: Exception) { }
        }.also { it.start() }
    }

    @Synchronized fun send(message: Map<String,String>) {
        try {
            val json = JSONObject(message).toString()
            if (json.length <= 8192) { writer?.write(json); writer?.newLine(); writer?.flush() }
        } catch (_: Exception) { }
    }

    suspend fun discover(): List<DiscoveredHost> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String,DiscoveredHost>()
        val ds = DatagramSocket()
        try {
            ds.broadcast = true
            ds.soTimeout = 700
            val bytes = MAGIC.toByteArray()
            val targets = listOf("255.255.255.255", "192.168.43.255", "192.168.137.255")
            targets.forEach { target ->
                try { ds.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(target), DISCOVERY_PORT)) } catch (_: Exception) {}
            }
            val until = SystemClock.elapsedRealtime() + 1800
            while (SystemClock.elapsedRealtime() < until) {
                try {
                    val buf = ByteArray(1024)
                    val packet = DatagramPacket(buf, buf.size)
                    ds.receive(packet)
                    val json = JSONObject(String(packet.data, 0, packet.length))
                    val ip = packet.address.hostAddress ?: continue
                    found[ip] = DiscoveredHost(json.optString("name", "Schach-Host"), ip, "Verfügbar")
                } catch (_: SocketTimeoutException) { }
            }
        } finally { ds.close() }
        found.values.toList()
    }

    fun localIp(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addresses = interfaces.nextElement().inetAddresses
                while (addresses.hasMoreElements()) {
                    val a = addresses.nextElement()
                    if (!a.isLoopbackAddress && a is Inet4Address) return a.hostAddress ?: ""
                }
            }
        } catch (_: Exception) {}
        return "IP in WLAN-Einstellungen prüfen"
    }

    fun close() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) {}
        try { server?.close() } catch (_: Exception) {}
        socket = null; server = null; writer = null
    }
}
