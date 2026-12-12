package com.qip.sbar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking

// ---------- QR scanner (CameraX + ZXing) ----------
@Composable fun QrScanner(modifier: Modifier = Modifier, onValue: (String) -> Unit) {
    val ctx = LocalContext.current
    val hasCam = remember { ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(hasCam) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Box(modifier.background(S2), Alignment.Center) { T("Camera permission needed to scan QR.", Mu, 13) }
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }

    AndroidView(factory = { c ->
        val previewView = androidx.camera.view.PreviewView(c)
        val providerFuture = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(c)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = androidx.camera.core.ImageAnalysis.Builder().setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                var last = 0L
                analysis.setAnalyzer(executor) { imageProxy ->
                    try {
                        val now = System.currentTimeMillis()
                        if (now - last <= 250) { imageProxy.close(); return@setAnalyzer }
                        val v = decodeFrameZx(imageProxy)
                        imageProxy.close()
                        if (v != null) { last = now; onValue(v) }
                    } catch (_: Exception) {
                        try { imageProxy.close() } catch (_: Exception) {}
                    }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(c))
        previewView
    }, modifier = modifier)
}


// Decode a QR/barcode from a CameraX frame using ZXing core (no ML Kit native libs).
private fun decodeFrameZx(imageProxy: androidx.camera.core.ImageProxy): String? = runCatching {
    val plane = imageProxy.planes.firstOrNull() ?: return null
    val buf = plane.buffer.duplicate()
    val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
    val rot = imageProxy.imageInfo.rotationDegrees
    val w = imageProxy.width
    val h = imageProxy.height
    val (sw, sh, data) = if (rot == 90 || rot == 270) rotateY(bytes, w, h, rot) else Triple(w, h, bytes)
    val source = PlanarYUVLuminanceSource(data, sw, sh, 0, 0, sw, sh, false)
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
    val result = reader.decode(bitmap)
    result?.text?.takeIf { it.isNotBlank() }
}.getOrNull()

private fun rotateY(data: ByteArray, width: Int, height: Int, rotation: Int): Triple<Int, Int, ByteArray> {
    val out = ByteArray(data.size)
    var i = 0
    if (rotation == 90) {
        for (x in 0 until width) for (y in height - 1 downTo 0) out[i++] = data[y * width + x]
        return Triple(height, width, out)
    }
    // 270
    for (x in width - 1 downTo 0) for (y in height - 1 downTo 0) out[i++] = data[y * width + x]
    return Triple(height, width, out)
}


internal class NearbyState(
    val status: String, val advertising: Boolean, val discovering: Boolean,
    val endpoints: List<Pair<String, String>>, val connected: List<Pair<String, String>>,
    val toggleAdvertise: () -> Unit, val toggleDiscover: () -> Unit,
    val connect: (String) -> Unit, val send: (String) -> Unit, val stopAll: () -> Unit
)

@Composable internal fun rememberNearby(vm: QipVm): NearbyState {
    val ctx = LocalContext.current
    val client = remember { runCatching { Nearby.getConnectionsClient(ctx) }.getOrNull() }
    var status by remember { mutableStateOf("Idle") }
    var advertising by remember { mutableStateOf(false) }
    var discovering by remember { mutableStateOf(false) }
    val endpoints = remember { mutableStateMapOf<String, String>() }
    val connected = remember { mutableStateMapOf<String, String>() }
    val strategy = Strategy.P2P_STAR
    val service = "com.qip.sbar.baton"

    fun neededPerms(): Array<String> {
        val p = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) { p += Manifest.permission.NEARBY_WIFI_DEVICES; p += Manifest.permission.BLUETOOTH_ADVERTISE; p += Manifest.permission.BLUETOOTH_CONNECT; p += Manifest.permission.BLUETOOTH_SCAN }
        else { p += Manifest.permission.ACCESS_FINE_LOCATION; if (Build.VERSION.SDK_INT >= 31) { p += Manifest.permission.BLUETOOTH_ADVERTISE; p += Manifest.permission.BLUETOOTH_CONNECT; p += Manifest.permission.BLUETOOTH_SCAN } }
        return p.toTypedArray()
    }
    fun hasPerms(): Boolean = neededPerms().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) status = "Permissions granted — tap again" else status = "Nearby permissions denied (use QR instead)"
    }
    fun ensurePerms(): Boolean { if (hasPerms()) return true; permLauncher.launch(neededPerms()); return false }

    val payloadCb = remember {
        object : PayloadCallback() {
            override fun onPayloadReceived(endpointId: String, payload: Payload) {
                val bytes = payload.asBytes() ?: return
                val msg = bytes.toString(Charsets.UTF_8)
                if (vm.isSyncPayload(msg)) {
                    status = "Sync payload received — review in Inbox to apply"
                    vm.queueIncomingSync(msg, connected[endpointId] ?: endpointId)
                } else {
                    val res = vm.import(msg)
                    status = "Received: $res"
                }
            }
            override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
                if (update.status == PayloadTransferUpdate.Status.SUCCESS) status = "Transfer complete"
            }
        }
    }
    val connLifecycle = remember {
        object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
                connected[endpointId] = info.endpointName
                client?.acceptConnection(endpointId, payloadCb)
                status = "Connecting to ${info.endpointName}…"
            }
            override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
                if (result.status.isSuccess) status = "Connected" else { connected.remove(endpointId); status = "Connection failed" }
            }
            override fun onDisconnected(endpointId: String) { connected.remove(endpointId); status = "Disconnected" }
        }
    }
    val endpointCb = remember {
        object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) { endpoints[endpointId] = info.endpointName }
            override fun onEndpointLost(endpointId: String) { endpoints.remove(endpointId) }
        }
    }

    fun stopAll() {
        try { client?.stopAdvertising(); client?.stopDiscovery(); client?.stopAllEndpoints() } catch (_: Exception) {}
        advertising = false; discovering = false; endpoints.clear(); connected.clear(); status = "Stopped"
    }
    fun toggleAdvertise() {
        if (advertising) { client?.stopAdvertising(); advertising = false; status = "Advertising stopped"; return }
        if (client == null) { status = "Nearby unavailable on this device (use QR)"; return }
        if (!ensurePerms()) return
        val opts = AdvertisingOptions.Builder().setStrategy(strategy).build()
        if (client == null) { status = "Nearby unavailable on this device (use QR)"; return }
        client.startAdvertising(vm.meLabel.take(20).ifBlank { "Baton" }, service, connLifecycle, opts)
            .addOnSuccessListener { advertising = true; status = "Advertising as ${vm.meLabel}" }
            .addOnFailureListener { status = "Advertise error: ${it.message}" }
    }
    fun toggleDiscover() {
        if (discovering) { client?.stopDiscovery(); discovering = false; status = "Discovery stopped"; return }
        if (client == null) { status = "Nearby unavailable on this device (use QR)"; return }
        if (!ensurePerms()) return
        val opts = DiscoveryOptions.Builder().setStrategy(strategy).build()
        if (client == null) { status = "Nearby unavailable on this device (use QR)"; return }
        client.startDiscovery(service, endpointCb, opts)
            .addOnSuccessListener { discovering = true; status = "Discovering…" }
            .addOnFailureListener { status = "Discover error: ${it.message}" }
    }
    fun connect(id: String) {
        if (client == null) { status = "Nearby unavailable on this device (use QR)"; return }
        client.requestConnection(vm.meLabel.take(20).ifBlank { "Baton" }, id, connLifecycle)
            .addOnSuccessListener { status = "Connection requested" }
            .addOnFailureListener { status = "Connect error: ${it.message}" }
    }
    fun send(payload: String) {
        if (connected.isEmpty()) { status = "No connected device"; return }
        val bytes = payload.toByteArray(Charsets.UTF_8)
        if (client == null) { status = "Nearby unavailable"; return }
        client.sendPayload(connected.keys.toList(), Payload.fromBytes(bytes))
            .addOnSuccessListener { status = "Sent to ${connected.size} device(s)" }
            .addOnFailureListener { status = "Send error: ${it.message}" }
    }
    DisposableEffect(Unit) { onDispose { try { client?.stopAdvertising(); client?.stopDiscovery(); client?.stopAllEndpoints() } catch (_: Exception) {} } }

    return NearbyState(status, advertising, discovering, endpoints.toList(), connected.toList(), ::toggleAdvertise, ::toggleDiscover, ::connect, ::send, ::stopAll)
}
