package com.qip.sbar

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

// ---------- Tasks ----------
@Composable fun TasksScreen(vm: QipVm) {
    val day by vm.day.collectAsState()
    var scope by remember { mutableStateOf(0) }
    val rows = day.filter { it.ward == vm.ward?.id && !it.archived && (scope == 1 || it.shift == vm.shift) }
        .flatMap { h -> h.tasks.map { h to it } }
        .sortedWith(compareBy<Pair<Handover, Task>>({ it.second.done }, { it.first.shift.ordinal }, { it.first.bed }))
    Column(Modifier.fillMaxSize()) {
        Head("Handoff tasks for next shift", "Tasks") { Chip("${rows.count { !it.second.done }} open", CA) }
        Seg(listOf("This shift", "Whole day"), scope) { scope = it }
        T("Mark done when completed by the receiving shift. Tap again to undo. Archived handovers are hidden.", Mu, 12, mod = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        if (rows.isEmpty()) Empty("No tasks", "Add handoff tasks in the Recommendation step of a handover.")
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.second.id }) { (h, t) ->
                Panel(click = { vm.toggle(h, t) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(t.done, { vm.toggle(h, t) }, colors = CheckboxDefaults.colors(checkedColor = CA, uncheckedColor = Mu, checkmarkColor = On))
                        Column(Modifier.weight(1f)) {
                            T(t.text, if (t.done) Mu else Tx, 14, deco = if (t.done) TextDecoration.LineThrough else TextDecoration.None)
                            T("Bed ${h.bed} · ${h.shift.label}${t.from?.let { " · carried from ${it.label}" } ?: " · for receiving shift"}${if (t.done) " · completed" else ""}", Mu, 11)
                        }
                        Chip(if (t.done) "Done" else h.sev.title(), if (t.done) CA else h.sev.col())
                    }
                }
            }
        }
    }
}

// ---------- Inbox ----------
@Composable fun InboxScreen(vm: QipVm) {
    var p by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    var scan by remember { mutableStateOf(false) }
    val asm = remember { QrAssembler() }
    var prog by remember { mutableStateOf(0 to 0) }
    var ack by remember { mutableStateOf<List<Handover>?>(null) }
    var pendingSync by remember { mutableStateOf<String?>(null) }
    var pendingPreview by remember { mutableStateOf<QipVm.SyncPreview?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(vm.pendingSyncPayload) {
        val raw = vm.pendingSyncPayload ?: return@LaunchedEffect
        runCatching {
            pendingPreview = vm.previewSyncPayload(raw)
            pendingSync = raw
            msg = "Sync payload received${vm.pendingSyncFrom?.let { " from $it" } ?: ""} — review before applying"
        }.onFailure { msg = it.message ?: "Invalid sync payload" }
        vm.pendingSyncPayload = null
        vm.pendingSyncFrom = null
    }

    ack?.let { list ->
        AlertDialog(
            onDismissRequest = { ack = null },
            title = { Text(if (list.size == 1) "Read-back confirmation" else "Acknowledge ${list.size} handovers") },
            text = {
                Text(
                    if (list.size == 1) "Confirm you received and read back Bed ${list[0].bed} (${list[0].patient}).\n\nS: ${list[0].sbar.s.take(120)}\nR: ${list[0].sbar.r.take(120)}"
                    else "Confirm you received and read back all ${list.size} handovers in this bundle (${list.map { it.shift.label }.distinct().joinToString(" + ")})."
                )
            },
            confirmButton = { TextButton({ list.forEach { vm.acknowledge(it, true) }; ack = null; msg = "Acknowledged with read-back" }) { Text("Acknowledge + read-back ✓") } },
            dismissButton = { TextButton({ list.forEach { vm.acknowledge(it, false) }; ack = null; msg = "Acknowledged (no read-back)" }) { Text("Acknowledge only") } }
        )
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Head("Received offline", "Inbox") }
        if (vm.inbox.size > 1) item {
            Panel {
                T("${vm.inbox.size} handovers received", Tx, 15, FontWeight.Bold)
                T("A bundle includes the earlier shifts of the day.", Mu, 12)
                Spacer(Modifier.height(10.dp)); Btn("Review & acknowledge all", Modifier.fillMaxWidth()) { ack = vm.inbox.toList() }
            }
        }
        if (pendingSync != null && pendingPreview != null) item {
            val pv = pendingPreview!!
            Panel {
                T("Sync preview", Tx, 16, FontWeight.Bold)
                T("From: ${pv.deviceName.ifBlank { "Unknown device" }}", Mu, 12)
                T("Contains: wards ${pv.counts["wards"] ?: 0}, handovers ${pv.counts["handovers"] ?: 0}, cycles ${pv.counts["cycles"] ?: 0}, templates ${pv.counts["templates"] ?: 0}, logs ${pv.counts["logs"] ?: 0}, tombstones ${pv.counts["tombstones"] ?: 0}", Mu, 12)
                Spacer(Modifier.height(6.dp))
                T("Will apply: ${pv.report.summary()}", if (pv.report.conflicts > 0) CB else CA, 12)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Apply sync", Modifier.weight(1f)) {
                        val payload = pendingSync ?: return@Btn
                        scope.launch {
                            msg = runCatching { vm.applySyncPayload(payload) }.getOrElse { "Sync failed: ${it.message}" }
                            pendingSync = null; pendingPreview = null
                        }
                    }
                    Ghost("Cancel", Modifier.weight(1f)) { pendingSync = null; pendingPreview = null; msg = "Sync canceled" }
                }
            }
        }
        if (vm.inbox.isEmpty() && vm.conflicts.isEmpty() && pendingSync == null) item { Empty("Nothing waiting", "Scan the sender's QR code, receive over Nearby, or paste a payload below.") }
        items(vm.inbox.sortedWith(compareBy<Handover>({ it.date }, { it.shift.ordinal }, { it.bed })), key = { "in-${it.id}-${it.version}" }) { h ->
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip("${vm.wardLabel(h.ward)} · ${h.shift.label}", Pr); Chip(h.sev.title(), h.sev.col()) }
                Spacer(Modifier.height(8.dp))
                T("Bed ${h.bed} · ${h.patient}", Tx, 15, FontWeight.Bold)
                T("from ${h.givenBy ?: "unknown"} · v${h.version}${h.givenAt?.let { " · ${fmt(it)}" } ?: ""}", Mu, 12)
                Spacer(Modifier.height(6.dp))
                T("S: ${h.sbar.s.take(110)}", Mu, 12); T("R: ${h.sbar.r.take(110)}", Mu, 12)
                TextButton({ ack = listOf(h) }) { Text("Review & acknowledge") }
            }
        }
        items(vm.conflicts.toList(), key = { "cf-${it.first.id}-${it.second.version}" }) { pair ->
            Panel {
                T("Conflict · Bed ${pair.first.bed} (${vm.wardLabel(pair.first.ward)} ${pair.first.shift.label})", CB, 14, FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                T("Mine: v${pair.first.version} · ${pair.first.status.name.lowercase()} · ${pair.first.givenBy ?: "-"}", Mu, 12)
                T("S: ${pair.first.sbar.s.take(80)}", Mu, 11); T("R: ${pair.first.sbar.r.take(80)}", Mu, 11)
                Spacer(Modifier.height(6.dp))
                T("Theirs: v${pair.second.version} · ${pair.second.status.name.lowercase()} · ${pair.second.givenBy ?: "-"}", Mu, 12)
                T("S: ${pair.second.sbar.s.take(80)}", Mu, 11); T("R: ${pair.second.sbar.r.take(80)}", Mu, 11)
                Row { TextButton({ vm.resolve(pair, pair.first) }) { Text("Keep mine") }; TextButton({ vm.resolve(pair, pair.second) }) { Text("Take theirs") } }
            }
        }
        val unknown = vm.unknownWardIds()
        if (unknown.isNotEmpty()) item {
            val all by vm.all.collectAsState()
            Panel {
                T("Unknown ward handovers", CB, 15, FontWeight.Bold)
                T("These handovers belong to wards removed from this device. Reassign them to keep them visible in ward filters.", Mu, 12)
                Spacer(Modifier.height(8.dp))
                unknown.forEach { wid ->
                    val count = all.count { it.ward == wid }
                    T("Unknown: $wid · $count handover(s)", Mu, 12)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vm.wards.take(3).forEach { w ->
                            TextButton({ vm.reassignUnknownWard(wid, w.id) }) { Text("Move to ${w.name}") }
                        }
                    }
                }
            }
        }
        item {
            Panel {
                Cap("Receive"); Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn(if (scan) "Stop scan" else "Scan QR", Modifier.weight(1f)) { scan = !scan; if (!scan) { asm.reset(); prog = 0 to 0 } }
                    Ghost("Copy my bundle", Modifier.weight(1f)) { val t = vm.payload(vm.bundle(true, false)); copyText(ctx, "payload", t); msg = "Copied your ${vm.shift.label} bundle" }
                }
                if (scan) {
                    Spacer(Modifier.height(10.dp))
                    QrScanner(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(16.dp))) { value ->
                        val full = asm.add(value); prog = asm.progress()
                        if (full != null) {
                            val payload = full
                            if (vm.isSyncPayload(payload)) {
                                scope.launch { runCatching { pendingPreview = vm.previewSyncPayload(payload); pendingSync = payload; msg = "Sync payload ready to review" }.onFailure { msg = it.message ?: "Invalid sync payload" } }
                            } else { msg = vm.import(payload) }
                            asm.reset(); prog = 0 to 0; scan = false
                        } else if (!value.startsWith("QIP1:")) {
                            val payload = value
                            if (vm.isSyncPayload(payload)) {
                                scope.launch { runCatching { pendingPreview = vm.previewSyncPayload(payload); pendingSync = payload; msg = "Sync payload ready to review" }.onFailure { msg = it.message ?: "Invalid sync payload" } }
                                asm.reset(); prog = 0 to 0; scan = false
                            } else {
                                val res = vm.import(payload)
                                if (!res.contains("Invalid")) { msg = res; asm.reset(); prog = 0 to 0; scan = false }
                            }
                        }
                    }
                    if (prog.second > 1) { Spacer(Modifier.height(6.dp)); T("Receiving ${prog.first}/${prog.second} frames… keep scanning", CA, 12) }
                }
                Spacer(Modifier.height(10.dp))
                T("Or paste a payload (handover or full sync)", Mu, 12); Spacer(Modifier.height(6.dp))
                Box {
                    Field(p, { p = it }, "Paste payload", min = 4, single = false, mod = Modifier.fillMaxWidth())
                    val clip = LocalClipboardManager.current
                    TextButton({ clip.getText()?.text?.let { p = it.text; msg = "Pasted from clipboard" } }, Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp)) { Text("Paste") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Import", Modifier.weight(1f)) {
                        if (p.isNotBlank()) {
                            val payload = p
                            if (vm.isSyncPayload(payload)) {
                                scope.launch { runCatching { pendingPreview = vm.previewSyncPayload(payload); pendingSync = payload; msg = "Sync payload ready to review" }.onFailure { msg = it.message ?: "Invalid sync payload" } }
                            } else { msg = vm.import(payload) }
                            p = ""
                        }
                    }
                    Ghost("Reset scan", Modifier.weight(1f)) { asm.reset(); prog = 0 to 0; msg = "Scanner reset" }
                }
                if (msg.isNotBlank()) { Spacer(Modifier.height(8.dp)); T(msg, if (msg.contains("Invalid") || msg.contains("failed")) CS else CA, 12) }
            }
        }
    }
}

@Composable fun ReportScreen(vm: QipVm) {
    val all by vm.all.collectAsState(); val log by vm.log.collectAsState(); val cycles by vm.cycles.collectAsState()
    var t by remember { mutableStateOf(0) }; var period by remember { mutableStateOf(0) }
    var customStart by remember { mutableStateOf(vm.date.minusDays(29).toString()) }
    var customEnd by remember { mutableStateOf(vm.date.toString()) }
    var selectedCycleId by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val today = vm.date.toString(); val weekAgo = vm.date.minusDays(6).toString()
    val cycle = cycles.firstOrNull { it.id == selectedCycleId } ?: cycles.firstOrNull { it.status == "active" }
    val label = when (period) { 0 -> "Selected day"; 1 -> "Last 7 days"; 2 -> "Last 30 days"; 3 -> "Custom period"; 4 -> "Cycle: ${cycle?.title ?: "none"}"; else -> "All time" }
    val shown = all.filter {
        when (period) {
            0 -> it.date == today
            1 -> it.date in weekAgo..today
            2 -> it.date >= vm.date.minusDays(29).toString() && it.date <= today
            3 -> it.date >= customStart && it.date <= customEnd
            4 -> cycle?.let { c -> vm.cycleItems(c).any { h -> h.id == it.id } } ?: false
            else -> true
        }
    }

    Column(Modifier.fillMaxSize()) {
        Head("QIP · full history on this device", "Report")
        Seg(listOf("Summary", "Log"), t) { t = it }
        if (t == 1) LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Ghost("Export log CSV", Modifier.weight(1f)) { shareTextFile(ctx, "baton-audit-log.csv", "text/csv", vm.logCsv()) }
                    Ghost("Share report", Modifier.weight(1f)) { shareTextFile(ctx, "baton-report.txt", "text/plain", vm.reportText(all, "all time")) }
                }
                Spacer(Modifier.height(6.dp)); T("Append-only and hash-chained. Stored on this device.", Mu, 11)
            }
            if (log.isEmpty()) item { T("No log entries yet.", Mu, 12) }
            items(log.reversed(), key = { "${it.ts}-${it.hash}" }) { e ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.width(2.dp).height(34.dp).background(Line))
                    Column(Modifier.weight(1f)) { T(e.text, Tx, 12); T("${fmtFull(e.ts)} · #${e.hash}", Mu, 10) }
                }
            }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 110.dp)) {
            Seg(listOf("Day", "7d", "30d", "Custom", "Cycle", "All"), period, Modifier.padding(16.dp, 0.dp)) { period = it }
            if (period == 3) Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(customStart, { customStart = it }, "Start YYYY-MM-DD", Modifier.weight(1f))
                Field(customEnd, { customEnd = it }, "End YYYY-MM-DD", Modifier.weight(1f))
            }
            if (period == 4) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cycles.isEmpty()) T("No QIP cycles yet. Add one in Settings > QIP cycle.", Mu, 12)
                    cycles.forEach { c ->
                        Panel(click = { selectedCycleId = c.id }) {
                            T((if (cycle?.id == c.id) "✓ " else "") + c.title, if (cycle?.id == c.id) Pr else Tx, 14, FontWeight.Bold)
                            T("${c.startDate} to ${c.endDate} · ${c.status} · ${if (c.wardId.isBlank()) "All wards" else vm.wardLabel(c.wardId)}", Mu, 12)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (shown.isEmpty()) Empty("No data for $label", "Handovers you create and receive appear here.")
            else Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val n = shown.size
                val rows = listOf(
                    Triple("Situation", CS, { h: Handover -> sec(h.sbar.s) }), Triple("Background", CB, { h: Handover -> sec(h.sbar.b) }),
                    Triple("Assessment", CA, { h: Handover -> sec(h.sbar.a) }), Triple("Recommendation", CR, { h: Handover -> sec(h.sbar.r, true) })
                )
                val avgs = rows.map { r -> shown.sumOf { r.third(it) } / n.toFloat() }
                Panel {
                    Cap("Avg completeness · $label"); Spacer(Modifier.height(4.dp))
                    T("%.1f / 8".format(shown.sumOf { it.score } / n.toFloat()), Tx, 40, FontWeight.Bold)
                    rows.forEachIndexed { i, r ->
                        Spacer(Modifier.height(10.dp)); T("${r.first}  %.1f/2".format(avgs[i]), r.second, 12, FontWeight.Bold)
                        LinearProgressIndicator({ (avgs[i] / 2f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)), r.second, S3)
                    }
                }
                val given = shown.count { it.status != Status.DRAFT }.coerceAtLeast(1)
                val rcv = shown.filter { it.status == Status.RECEIVED }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("${100 * rcv.size / given}%", "Acknowledged", CA, Modifier.weight(1f))
                    Stat("${100 * rcv.count { it.readBack } / rcv.size.coerceAtLeast(1)}%", "Read-back", Pr, Modifier.weight(1f))
                    Stat("$n", "Handovers", Tx, Modifier.weight(1f))
                }
                if (cycle != null && period == 4) Panel {
                    Cap("Cycle progress"); Spacer(Modifier.height(6.dp))
                    T("Prepared by: ${cycle.preparedBy.ifBlank { "-" }}", Mu, 12)
                    T("Participating members: ${cycle.participants.ifBlank { "-" }}", Mu, 12)
                    T("Head/In-charge: ${cycle.head.ifBlank { "-" }}", Mu, 12)
                    T("Under supervision of: ${cycle.supervisor.ifBlank { "-" }}", Mu, 12)
                    T("Period: ${cycle.startDate} to ${cycle.endDate}", Mu, 12)
                }
                Panel {
                    Cap("By shift"); Spacer(Modifier.height(6.dp))
                    Shift.values().forEach { s -> val l = shown.filter { it.shift == s }; if (l.isNotEmpty()) T("${s.label}: %.1f/8 over ${l.size}".format(l.sumOf { it.score } / l.size.toFloat()), Tx, 13) }
                    Spacer(Modifier.height(8.dp)); Cap("By ward"); Spacer(Modifier.height(6.dp))
                    val wardIds = (vm.wards.map { it.id } + shown.map { it.ward }).distinct()
                    wardIds.forEach { wid -> val l = shown.filter { it.ward == wid }; if (l.isNotEmpty()) T("${vm.wardLabel(wid)}: %.1f/8 over ${l.size}".format(l.sumOf { it.score } / l.size.toFloat()), Tx, 13) }
                }
                val tips = listOf("Make a one-line situation mandatory before Give.", "Add code status, allergies and key meds to Background.", "Require a working impression, not just 'stable'.", "Require an if-then contingency for every unstable/watch patient.")
                val weak = avgs.indexOf(avgs.minOrNull() ?: 0f)
                Panel { T("How to improve", CB, 14, FontWeight.Bold); Spacer(Modifier.height(4.dp)); T("${rows[weak].first} is the weakest section. ${tips[weak]}", Tx, 13) }
                Panel {
                    Cap("Export"); Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ghost("Report CSV", Modifier.weight(1f)) { shareTextFile(ctx, "baton-qip-report.csv", "text/csv", vm.reportCsv(shown)) }
                        Ghost("Report text", Modifier.weight(1f)) { shareTextFile(ctx, "baton-qip-report.txt", "text/plain", vm.reportText(shown, label, if (period == 4) cycle else null)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ghost("Handover sheet", Modifier.weight(1f)) { shareTextFile(ctx, "baton-handover-sheet.txt", "text/plain", vm.handoverSheetText(shown, label)) }
                        Ghost("Audit log CSV", Modifier.weight(1f)) { shareTextFile(ctx, "baton-audit-log.csv", "text/csv", vm.logCsv()) }
                    }
                }
                T("Baton is a communication/QIP aid, not a medical record. Data stays on this device.", Mu, 11)
            }
        }
    }
}
