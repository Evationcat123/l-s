package de.openai.lanchess

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { ChessApp() } }
    }
}

class ChessViewModel : ViewModel() {
    var name by mutableStateOf("")
    var screen by mutableStateOf("home")
    var status by mutableStateOf("Nicht verbunden")
    var hostIp by mutableStateOf("")
    var opponent by mutableStateOf("")
    var color by mutableStateOf("WHITE")
    var hosts by mutableStateOf(listOf<DiscoveredHost>())
    var boardFen by mutableStateOf(Chess.START_FEN)
    var selected by mutableStateOf<Int?>(null)
    var legalTargets by mutableStateOf(emptySet<Int>())
    var lastMove by mutableStateOf<Pair<Int,Int>?>(null)
    var message by mutableStateOf("")
    var moves by mutableStateOf(listOf<String>())
    private val network = LanNetwork()
    private var game = Chess()
    private var hostMode = false

    fun host() {
        if (name.isBlank()) { message = "Bitte zuerst einen Benutzernamen eingeben."; return }
        viewModelScope.launch {
            try {
                hostMode = true
                status = "Warte auf Mitspieler · Port ${LanNetwork.PORT}"
                screen = "lobby"
                network.startServer(name) { peer ->
                    opponent = peer
                    status = "Spieler verbunden"
                } { incoming ->
                    onRemoteMessage(incoming)
                }
                hostIp = network.localIp()
                message = "Hotspot aktivieren und dem Mitspieler die IP $hostIp mitteilen."
            } catch (e: Exception) { message = "Server konnte nicht starten: ${e.message}" }
        }
    }

    fun scan() {
        if (name.isBlank()) { message = "Bitte zuerst einen Benutzernamen eingeben."; return }
        screen = "scan"
        status = "Suche im lokalen WLAN …"
        viewModelScope.launch {
            hosts = network.discover()
            if (hosts.isEmpty()) message = "Keine Hosts gefunden. Broadcast kann durch den Hotspot blockiert sein – IP manuell eingeben."
        }
    }

    fun connect(ip: String) {
        viewModelScope.launch {
            try {
                hostMode = false
                status = "Verbinde mit $ip …"
                network.connect(ip, name) { incoming -> onRemoteMessage(incoming) }
                hostIp = ip
                opponent = network.peerName
                color = "BLACK"
                status = "Verbunden"
                screen = "lobby"
                message = "Mit $opponent verbunden. Der Host startet die Partie."
            } catch (e: Exception) { status = "Verbindung fehlgeschlagen"; message = e.message ?: "Verbindung fehlgeschlagen" }
        }
    }

    fun startGame() {
        if (!hostMode || opponent.isBlank()) return
        game = Chess()
        boardFen = game.fen()
        color = "WHITE"
        screen = "game"
        status = "Verbunden"
        network.send(mapOf("type" to "start", "fen" to boardFen, "white" to name, "black" to opponent))
    }

    fun tap(square: Int) {
        if (screen != "game" || game.turn != color) return
        val from = selected
        if (from != null && square in legalTargets) {
            val move = game.move(from, square)
            if (move != null) {
                lastMove = from to square
                boardFen = game.fen()
                moves = moves + move
                selected = null; legalTargets = emptySet()
                network.send(mapOf("type" to "move", "uci" to move, "fen" to boardFen))
                message = game.result()
            }
        } else {
            if (game.pieceAt(square)?.first == color) {
                selected = square
                legalTargets = game.legalMovesFrom(square).map { it.second }.toSet()
            } else { selected = null; legalTargets = emptySet() }
        }
    }

    private fun onRemoteMessage(msg: Map<String,String>) {
        when (msg["type"]) {
            "hello" -> {
                if (hostMode) {
                    opponent = msg["name"] ?: "Mitspieler"
                    network.send(mapOf("type" to "welcome", "name" to name, "color" to "BLACK"))
                }
            }
            "welcome" -> { opponent = msg["name"] ?: "Host"; color = "BLACK"; status = "Verbunden" }
            "start" -> {
                game = Chess(msg["fen"] ?: Chess.START_FEN)
                opponent = msg["white"] ?: "Host"
                color = "BLACK"
                boardFen = game.fen()
                screen = "game"
            }
            "move" -> {
                val uci = msg["uci"] ?: return
                if (uci.length !in 4..5) return
                val from = Chess.index(uci.substring(0,2)); val to = Chess.index(uci.substring(2,4))
                if (from >= 0 && to >= 0) {
                    game.move(from,to, if (uci.length == 5) uci[4] else null)
                    boardFen = game.fen()
                    lastMove = from to to
                    moves = moves + uci
                    message = game.result()
                }
            }
        }
    }

    fun leave() {
        network.close()
        screen = "home"; status = "Nicht verbunden"; opponent = ""; selected = null; legalTargets = emptySet()
    }

    override fun onCleared() { network.close() }
}

@Composable
fun ChessApp(vm: ChessViewModel = viewModel()) {
    var manualIp by remember { mutableStateOf("") }
    var showLeave by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("♟ LAN CHESS", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("v1.0", color = MaterialTheme.colorScheme.secondary)
            }
            when (vm.screen) {
                "home" -> {
                    Text("Spiele Schach – direkt im WLAN oder Hotspot.", style = MaterialTheme.typography.bodyLarge)
                    OutlinedTextField(vm.name, { vm.name = it.take(24) }, label = { Text("Dein Benutzername") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { vm.host() }, modifier = Modifier.fillMaxWidth(), enabled = vm.name.isNotBlank()) { Text("SERVER · Spiel hosten") }
                    OutlinedButton(onClick = { vm.scan() }, modifier = Modifier.fillMaxWidth(), enabled = vm.name.isNotBlank()) { Text("CLIENT · Spiel beitreten") }
                    InfoCard("So funktioniert's", "Spieler A aktiviert seinen Android-Hotspot und startet den Server. Spieler B verbindet sich mit diesem WLAN und sucht nach Hosts. Falls die Suche nichts findet, die Host-IP manuell eingeben.")
                }
                "scan" -> {
                    Text("Verfügbare Spiele", style = MaterialTheme.typography.titleLarge)
                    Button(onClick = { vm.scan() }) { Text("Erneut suchen") }
                    LazyColumn(Modifier.weight(1f)) {
                        items(vm.hosts) { host ->
                            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { vm.connect(host.ip) }) {
                                Column(Modifier.padding(14.dp)) { Text(host.name, fontWeight = FontWeight.Bold); Text("${host.ip}:${LanNetwork.PORT} · ${host.status}") }
                            }
                        }
                    }
                    OutlinedTextField(manualIp, { manualIp = it }, label = { Text("Host-IP manuell eingeben") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(onClick = { vm.connect(manualIp.trim()) }, enabled = manualIp.trim().isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Mit IP verbinden") }
                    TextButton(onClick = { vm.leave() }) { Text("Zurück") }
                }
                "lobby" -> {
                    Text("Spiel-Lobby", style = MaterialTheme.typography.titleLarge)
                    InfoCard("Verbindungsstatus", vm.status)
                    if (vm.hostIp.isNotBlank()) InfoCard("Host-Adresse", "${vm.hostIp}:${LanNetwork.PORT}")
                    InfoCard("Mitspieler", if (vm.opponent.isBlank()) "Warte auf Verbindung …" else vm.opponent)
                    if (vm.color == "WHITE" && vm.opponent.isNotBlank()) Button(onClick = { vm.startGame() }, modifier = Modifier.fillMaxWidth()) { Text("Partie starten") }
                    Text("Der Client spielt Schwarz. Der Host spielt Weiß.", color = MaterialTheme.colorScheme.secondary)
                    TextButton(onClick = { vm.leave() }) { Text("Lobby verlassen") }
                }
                "game" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(vm.opponent); Text(if (vm.color == "WHITE") "Schwarz" else "Weiß", color = MaterialTheme.colorScheme.secondary) }
                        Column(horizontalAlignment = Alignment.End) { Text(vm.name); Text(if (vm.color == "WHITE") "Weiß" else "Schwarz", color = MaterialTheme.colorScheme.secondary) }
                    }
                    Text(if (vm.boardFen.split(" ").getOrNull(1) == if (vm.color == "WHITE") "w" else "b") "Du bist am Zug" else "Gegner ist am Zug", fontWeight = FontWeight.SemiBold)
                    ChessBoard(vm)
                    Text("Verbindung: ${vm.status}", color = MaterialTheme.colorScheme.secondary)
                    if (vm.message.isNotBlank()) Text(vm.message)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showLeave = true }, modifier = Modifier.weight(1f)) { Text("Partie beenden") }
                        OutlinedButton(onClick = { vm.leave() }, modifier = Modifier.weight(1f)) { Text("Trennen") }
                    }
                    Text("Züge: ${vm.moves.takeLast(8).joinToString("  ")}", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (vm.message.isNotBlank() && vm.screen != "game") Text(vm.message, color = MaterialTheme.colorScheme.error)
        }
    }
    if (showLeave) AlertDialog(onDismissRequest = { showLeave = false }, title = { Text("Partie beenden?") }, text = { Text("Die Verbindung wird getrennt.") }, confirmButton = { TextButton(onClick = { showLeave = false; vm.leave() }) { Text("Beenden") } }, dismissButton = { TextButton(onClick = { showLeave = false }) { Text("Abbrechen") } })
}

@Composable
fun InfoCard(title: String, body: String) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp)) { Text(title, fontWeight = FontWeight.Bold); Spacer(Modifier.height(4.dp)); Text(body) }
    }
}

@Composable
fun ChessBoard(vm: ChessViewModel) {
    val board = remember(vm.boardFen) { Chess(vm.boardFen) }
    Column(Modifier.fillMaxWidth().aspectRatio(1f)) {
        for (r in 0..7) Row(Modifier.weight(1f)) {
            for (c in 0..7) {
                val idx = r * 8 + c
                val piece = board.pieceAt(idx)?.second
                val isLight = (r + c) % 2 == 0
                val isSelected = vm.selected == idx
                val isLast = vm.lastMove?.let { it.first == idx || it.second == idx } == true
                val bg = when { isSelected -> Color(0xFFB7C96B); idx in vm.legalTargets -> Color(0xFF9BAF78); isLast -> Color(0xFFC9B86A); isLight -> Color(0xFFF0D9B5); else -> Color(0xFFB58863) }
                Box(Modifier.weight(1f).fillMaxHeight().background(bg).clickable { vm.tap(idx) }, contentAlignment = Alignment.Center) {
                    if (piece != null) Text(piece, style = MaterialTheme.typography.headlineMedium, color = Color(0xFF171717))
                    if (idx in vm.legalTargets && piece == null) Box(Modifier.size(10.dp).background(Color(0x66000000), RoundedCornerShape(50)))
                }
            }
        }
    }
}
