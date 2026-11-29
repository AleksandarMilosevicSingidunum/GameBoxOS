package com.gamebox.remote

import android.os.Bundle
import android.os.SystemClock
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.roundToInt

private val RemoteBackground = Color(0xFF111216)
private val RemoteSurface = Color(0xFF24252B)
private val RemoteAccent = Color(0xFFB9A3FF)

class RemoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = RemoteAccent, onPrimary = Color(0xFF21163C), background = RemoteBackground,
                onBackground = Color.White, surface = RemoteSurface, onSurface = Color.White,
                surfaceVariant = Color(0xFF34353D), onSurfaceVariant = Color(0xFFC5C5CE),
            )) { Surface(Modifier.fillMaxSize(), color = RemoteBackground) { RemoteScreen() } }
        }
    }

    @Composable
    private fun RemoteScreen() {
        val store = remember { RemotePairingStore(applicationContext) }
        val saved = remember { store.load() }
        val scope = rememberCoroutineScope()
        val queue = remember { RemoteCommandQueue() }
        val context = LocalContext.current
        val sensorManager = remember(context) { context.getSystemService(SensorManager::class.java) }
        val gyroscope = remember(sensorManager) { sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }
        var host by remember { mutableStateOf(saved?.host.orEmpty()) }
        var port by remember { mutableIntStateOf(saved?.port ?: 49_501) }
        var deviceName by remember { mutableStateOf("GameBox on HONOR") }
        var connected by remember { mutableStateOf(false) }
        var scanning by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf(if (saved == null) "Searching your Wi-Fi for GameBox…" else "Reconnecting to saved GameBox…") }
        var keyboardOpen by remember { mutableStateOf(false) }
        var manualAddressOpen by remember { mutableStateOf(false) }
        var manualHost by remember { mutableStateOf("") }
        var manualPort by remember { mutableStateOf("49501") }
        var airMouseEnabled by remember { mutableStateOf(false) }
        var typedText by remember { mutableStateOf("") }

        suspend fun request(action: String, text: String? = null): Boolean {
            val target = RemotePairing(host, port, "")
            return try {
                queue.execute { withContext(Dispatchers.IO) { RemoteClient(target).send(action, text) } }
                connected = true
                status = "Connected on your Wi-Fi"
                true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (error !is RemoteCommandQueueFullException) connected = false
                status = error.message ?: "GameBox could not be reached"
                false
            }
        }

        fun send(action: String, text: String? = null) { scope.launch { request(action, text) } }

        fun findGameBox() {
            scanning = true
            status = "Scanning your Wi-Fi…"
            scope.launch {
                try {
                    val found = withContext(Dispatchers.IO) { discoverGameBox() }
                    val target = RemotePairing(found.host, found.port, "")
                    queue.execute { withContext(Dispatchers.IO) { RemoteClient(target).send("status") } }
                    host = found.host
                    port = found.port
                    deviceName = found.name.ifBlank { "GameBox on HONOR" }
                    store.save(target)
                    connected = true
                    status = "Connected on your Wi-Fi"
                } catch (error: Exception) {
                    connected = false
                    status = error.message ?: "GameBox was not found. Check that both phones use the same Wi-Fi and that GameBox Remote is enabled."
                } finally { scanning = false }
            }
        }

        DisposableEffect(airMouseEnabled, connected, host, port, gyroscope) {
            if (!airMouseEnabled || !connected || gyroscope == null || sensorManager == null) {
                onDispose { }
            } else {
                var previousTimestamp = 0L
                var lastSentAt = 0L
                val motionQueue = RemoteMotionQueue()
                val motionWorker = scope.launch {
                    while (currentCoroutineContext().isActive) {
                        val (dx, dy) = motionQueue.receive() ?: break
                        runCatching {
                            queue.execute {
                                withContext(Dispatchers.IO) {
                                    RemoteClient(RemotePairing(host, port, "")).movePointer(dx, dy)
                                }
                            }
                        }.onFailure { error ->
                            if (error is CancellationException) throw error
                            if (error !is RemoteCommandQueueFullException) {
                                status = error.message ?: "Air mouse disconnected"
                                connected = false
                                airMouseEnabled = false
                            }
                        }
                    }
                }
                val listener = object : SensorEventListener {
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    override fun onSensorChanged(event: SensorEvent) {
                        if (previousTimestamp == 0L) { previousTimestamp = event.timestamp; return }
                        val deltaSeconds = ((event.timestamp - previousTimestamp).coerceAtMost(100_000_000L)) / 1_000_000_000f
                        previousTimestamp = event.timestamp
                        val now = SystemClock.uptimeMillis()
                        if (now - lastSentAt < 40L) return
                        lastSentAt = now
                        val dx = (-event.values[1] * deltaSeconds * 520f).roundToInt().coerceIn(-80, 80)
                        val dy = (event.values[0] * deltaSeconds * 520f).roundToInt().coerceIn(-80, 80)
                        if (dx == 0 && dy == 0) return
                        motionQueue.offer(dx, dy)
                    }
                }
                sensorManager.registerListener(listener, gyroscope, SensorManager.SENSOR_DELAY_GAME)
                onDispose {
                    sensorManager.unregisterListener(listener)
                    motionQueue.close()
                    motionWorker.cancel()
                    scope.launch { runCatching { withContext(Dispatchers.IO) { RemoteClient(RemotePairing(host, port, "")).send("mouse_hide") } } }
                }
            }
        }

        LaunchedEffect(Unit) {
            if (saved != null) {
                status = "Reconnecting to saved GameBox…"
                try {
                    val reconnected = withContext(Dispatchers.IO) { reconnectRemembered(saved) }
                    host = reconnected.host
                    port = reconnected.port
                    store.save(reconnected)
                    connected = true
                    status = "Connected on your Wi-Fi"
                } catch (error: Exception) {
                    connected = false
                    status = error.message ?: "Saved GameBox could not be reached. Searching your Wi-Fi…"
                    findGameBox()
                }
            } else findGameBox()
        }

        Column(
            Modifier.fillMaxSize().background(RemoteBackground).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("GAMEBOX REMOTE", style = MaterialTheme.typography.labelMedium, color = RemoteAccent)
                    Text(deviceName, style = MaterialTheme.typography.headlineSmall)
                }
                TextButton(enabled = !scanning, onClick = { findGameBox() }) { Text(if (scanning) "Scanning…" else "⟳  Find") }
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = RemoteSurface)) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(RemoteAccent.copy(alpha = .16f), CircleShape), contentAlignment = Alignment.Center) {
                        Text("⌂", color = RemoteAccent, style = MaterialTheme.typography.titleLarge)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (connected) "GameBox connected" else "GameBox")
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    Text(if (connected) "●" else "○", color = if (connected) Color(0xFF79D69A) else RemoteAccent)
                }
            }

            if (!connected && !scanning) {
                TextButton(onClick = { manualHost = host; manualAddressOpen = true }) {
                    Text("Enter GameBox address")
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RemoteAction("⌨", "Keyboard", Modifier.weight(1f), enabled = connected) { keyboardOpen = true }
                RemoteAction(if (airMouseEnabled) "◎" else "⊙", if (airMouseEnabled) "Air mouse on" else "Air mouse", Modifier.weight(1f), enabled = connected && gyroscope != null) {
                    airMouseEnabled = !airMouseEnabled
                    status = if (airMouseEnabled) "Tilt your phone to move the pointer in GameBox; tap the center to select." else "Air mouse off"
                }
                RemoteAction("◀", "Back", Modifier.weight(1f), enabled = connected) { send("back") }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RemoteAction("−", "Volume", Modifier.weight(1f), enabled = connected) { send("volume_down") }
                RemoteAction("◖", "Mute", Modifier.weight(1f), enabled = connected) { send("mute") }
                RemoteAction("+", "Volume", Modifier.weight(1f), enabled = connected) { send("volume_up") }
            }

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RemotePadButton("▲", enabled = connected) { request("up") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RemotePadButton("◀", enabled = connected) { request("left") }
                        Button(
                            onClick = { send(if (airMouseEnabled) "mouse_click" else "select") }, enabled = connected,
                            modifier = Modifier.size(90.dp), shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = RemoteAccent),
                        ) { Text("OK", color = Color(0xFF21163C), style = MaterialTheme.typography.titleLarge) }
                        RemotePadButton("▶", enabled = connected) { request("right") }
                    }
                    RemotePadButton("▼", enabled = connected) { request("down") }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RemoteAction("⌂", "GameBox home", Modifier.weight(1f), enabled = connected) { send("gamebox") }
                RemoteAction("⏯", "Play / pause", Modifier.weight(1.5f), enabled = connected) { send("play_pause") }
            }
        }

        if (keyboardOpen) AlertDialog(
            onDismissRequest = { keyboardOpen = false },
            title = { Text("Type for GameBox") },
            text = { Column {
                OutlinedTextField(typedText, { typedText = it.take(128) }, label = { Text("Search or enter text") }, singleLine = true)
                TextButton(onClick = { send("backspace") }) { Text("Delete previous character") }
            } },
            confirmButton = { TextButton(enabled = typedText.isNotBlank() && connected, onClick = {
                val textToSend = typedText
                scope.launch {
                    if (request("text", textToSend)) {
                        typedText = ""
                        keyboardOpen = false
                    }
                }
            }) { Text("Send") } },
            dismissButton = { TextButton(onClick = {
                keyboardOpen = false
            }) { Text("Close") } },
            containerColor = RemoteSurface,
        )

        if (manualAddressOpen) AlertDialog(
            onDismissRequest = { manualAddressOpen = false },
            title = { Text("Connect to GameBox") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = manualHost,
                        onValueChange = { manualHost = it.trim().take(253) },
                        label = { Text("HONOR address on Wi-Fi") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = manualPort,
                        onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                        label = { Text("Remote port (default 49501)") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = manualHost.isNotBlank() && !scanning, onClick = {
                    val targetHost = manualHost.trim()
                    val targetPort = manualPort.toIntOrNull()
                    if (targetPort == null || targetPort !in 10_240..65_535) {
                        status = "Enter a valid port from 10240 to 65535."
                    } else {
                        scanning = true
                        status = "Checking GameBox on your Wi-Fi…"
                        scope.launch {
                            try {
                                val target = RemotePairing(targetHost, targetPort, "")
                                withContext(Dispatchers.IO) { RemoteClient(target).send("status") }
                                host = targetHost
                                port = targetPort
                                deviceName = "GameBox on HONOR"
                                store.save(target)
                                connected = true
                                status = "Connected on your Wi-Fi"
                                manualAddressOpen = false
                            } catch (error: Exception) {
                                connected = false
                                status = error.message ?: "Could not reach GameBox at that address."
                            } finally {
                                scanning = false
                            }
                        }
                    }
                }) { Text(if (scanning) "Checking…" else "Connect") }
            },
            dismissButton = { TextButton(onClick = { manualAddressOpen = false }) { Text("Cancel") } },
            containerColor = RemoteSurface,
        )
    }

    @Composable
    private fun RemoteAction(label: String, title: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.height(72.dp), shape = RoundedCornerShape(18.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleLarge)
                Text(title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }

    @Composable
    private fun RemotePadButton(label: String, enabled: Boolean, onPress: suspend () -> Boolean) {
        val interactions = remember { MutableInteractionSource() }
        val pressed by interactions.collectIsPressedAsState()
        val scope = rememberCoroutineScope()
        var repeated by remember { mutableStateOf(false) }
        suspend fun sendFromPress(): Boolean {
            val result = CompletableDeferred<Boolean>()
            scope.launch { result.complete(onPress()) }
            return result.await()
        }
        LaunchedEffect(pressed) {
            if (pressed) {
                repeated = false
                delay(350)
                while (pressed) {
                    repeated = true
                    if (!sendFromPress()) break
                    delay(130)
                }
            } else {
                delay(250)
                repeated = false
            }
        }
        OutlinedButton(
            onClick = { if (!repeated) scope.launch { onPress() } }, enabled = enabled,
            modifier = Modifier.size(62.dp), shape = CircleShape, interactionSource = interactions,
        ) {
            Text(label, style = MaterialTheme.typography.titleLarge)
        }
    }
}

internal class RemoteCommandQueue {
    private val mutex = Mutex()
    private val waiting = java.util.concurrent.atomic.AtomicInteger()
    suspend fun <T> execute(request: suspend () -> T): T {
        if (waiting.incrementAndGet() > MAX_PENDING) {
            waiting.decrementAndGet()
            throw RemoteCommandQueueFullException()
        }
        return try { mutex.withLock { request() } } finally { waiting.decrementAndGet() }
    }

    private companion object { const val MAX_PENDING = 8 }
}

internal class RemoteCommandQueueFullException : IllegalStateException("Remote is busy. Try again.")
