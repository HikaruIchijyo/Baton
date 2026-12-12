package com.qip.sbar

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable fun ShareScreen(vm: QipVm, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by vm.all.collectAsState()
    var m by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(0) } // 0 handovers, 1 full sync
    var earlier by remember { mutableStateOf(true) }
    var allWards by remember { mutableStateOf(false) }
    var includeLogs by remember { mutableStateOf(true) }
    val list = remember(all, earlier, allWards, vm.shift, vm.ward, vm.date) { vm.bundle(earlier, allWards) }
    var syncPayload by remember { mutableStateOf("") }
    var syncBusy by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf("") }
    LaunchedEffect(mode, includeLogs, all.size, vm.cycles.collectAsState().value.size, vm.templates.collectAsState().value.size, vm.wards.size) {
        if (mode == 1) {
            syncBusy = true
            syncPayload = runCatching { vm.buildSyncPayload(includeProfile = false, includeLogs = includeLogs) }.getOrDefault("")
            syncBusy = false
        }
    }
    val payload = remember(list, mode, syncPayload) { if (mode == 1) syncPayload else vm.payload(list) }
    val frames = remember(payload) { vm.frames(payload) }
    val mustMulti = payload.length > 1800            // a single QR tops out around 2.9k chars; stay well below
    var multi by remember(payload) { mutableStateOf(mustMulti) }
    var i by remember { mutableStateOf(0) }
    LaunchedEffect(frames, multi) { i = 0; while (multi && frames.size > 1) { delay(900); i = (i + 1) % frames.size } }
    val nearby = rememberNearby(vm)
    val shifts = list.map { it.shift.label }.distinct().joinToString(" + ").ifBlank { "nothing yet" }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(12.dp, 10.dp, 16.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph("‹") { back() }
            Column(Modifier.padding(start = 12.dp)) { T("Share handover", Tx, 18, FontWeight.Bold); T("${if (allWards) "All wards" else vm.ward?.name ?: vm.wardLabel(vm.ward?.id ?: "")} · ${vm.shift.label} · ${vm.date}", Mu, 11) }
        }
        Seg(listOf("QR code", "Nearby (offline)"), m) { m = it }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                T(if (mode == 1) "Full device sync" else "${list.size} handover${if (list.size == 1) "" else "s"} · $shifts", Tx, 15, FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Seg(listOf("Handovers", "Full sync"), mode) { mode = it }
                Spacer(Modifier.height(8.dp))
                if (mode == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { T("Include earlier shifts of the day", Tx, 13); T("Evening → Night also sends the morning (Day) data.", Mu, 11) }
                        Switch(earlier, { earlier = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) { T("All wards", Tx, 13, mod = Modifier.weight(1f)); Switch(allWards, { allWards = it }) }
                } else {
                    T("Syncs wards, handovers, QIP cycles, checklist templates, and audit log. Profile stays local by default. Encrypted payload with preview/confirm on receive.", Mu, 12)
                    Row(verticalAlignment = Alignment.CenterVertically) { T("Include audit log", Tx, 13, mod = Modifier.weight(1f)); Switch(includeLogs, { includeLogs = it }) }
                    if (syncBusy) T("Preparing sync payload…", Mu, 12)
                    if (syncMsg.isNotBlank()) T(syncMsg, CA, 12)
                }
            }
            if (mode == 0 && list.isEmpty()) Empty("Nothing to share yet", "Give a handover first. Drafts are never shared.")
            else if (mode == 1 && syncPayload.isBlank()) Empty("Sync payload not ready", "Wait a moment, or reopen Share.")
            else if (m == 0) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Qr(if (multi) frames[i % frames.size] else payload, Modifier.size(280.dp))
                if (multi && frames.size > 1) T("Frame ${i % frames.size + 1} of ${frames.size} · keep the phones steady", Mu, 12)
                else T("Scan this QR to receive the handover.", Mu, 12)
                if (!mustMulti && frames.size > 1) TextButton({ multi = !multi }) { Text(if (multi) "Show single QR" else "Use multi-frame mode") }
                T("Payload ${payload.length} chars${if (mustMulti) " · animated because it is large" else ""}", Mu, 11)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Ghost("Copy payload") { copyText(ctx, "payload", payload) }
                    Ghost("Share payload") { shareTextFile(ctx, "baton-${vm.shift.name}.txt", "text/plain", payload) }
                }
                T("No internet or server needed.", Mu, 11)
            } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                T("Nearby Connections (offline Wi‑Fi Direct / Bluetooth)", Tx, 14, FontWeight.Bold)
                T("Both devices open this screen. One advertises, the other discovers and connects, then send.", Mu, 12)
                T("Status: ${nearby.status}", if (nearby.status.contains("error", true) || nearby.status.contains("denied", true)) CS else CA, 12)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn(if (nearby.advertising) "Stop advertising" else "Advertise", Modifier.weight(1f)) { nearby.toggleAdvertise() }
                    Ghost(if (nearby.discovering) "Stop discover" else "Discover", Modifier.weight(1f)) { nearby.toggleDiscover() }
                }
                if (nearby.endpoints.isNotEmpty()) {
                    Cap("Nearby devices")
                    nearby.endpoints.forEach { (id, name) -> Panel { Row(verticalAlignment = Alignment.CenterVertically) { T(name, Tx, 14, mod = Modifier.weight(1f)); TextButton({ nearby.connect(id) }) { Text("Connect") } } } }
                }
                if (nearby.connected.isNotEmpty()) {
                    Cap("Connected"); nearby.connected.forEach { (_, name) -> T("• $name", Mu, 12) }
                    Btn("Send ${list.size} handover${if (list.size == 1) "" else "s"}", Modifier.fillMaxWidth()) { nearby.send(payload) }
                }
                Ghost("Stop Nearby", Modifier.fillMaxWidth()) { nearby.stopAll() }
                T("If Nearby fails (permissions or radio), use QR or copy the payload. Both work fully offline.", Mu, 11)
            }
        }
    }
}
