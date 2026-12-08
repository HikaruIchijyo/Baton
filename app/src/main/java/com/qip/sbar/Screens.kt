package com.qip.sbar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.mutableStateMapOf
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

// ---------- small building blocks ----------
private val R16 = RoundedCornerShape(14.dp)
fun Sev.col() = when (this) { Sev.UNSTABLE -> CS; Sev.WATCH -> CB; Sev.STABLE -> CA }
fun fmt(ts: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

@Composable fun T(s: String, c: Color = Tx, sz: Int = 14, w: FontWeight = FontWeight.Normal) = Text(s, color = c, fontSize = sz.sp, fontWeight = w)
@Composable fun Btn(s: String, mod: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) = Button(click, mod, enabled = enabled, shape = RoundedCornerShape(14.dp)) { Text(s) }
@Composable fun Card2(mod: Modifier = Modifier, click: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(mod.fillMaxWidth().clip(R16).background(S1).let { if (click != null) it.clickable(onClick = click) else it }.padding(14.dp), content = content)
@Composable fun Chip(s: String, fg: Color) = Box(Modifier.clip(RoundedCornerShape(8.dp)).background(fg.copy(alpha = .18f)).padding(8.dp, 4.dp)) { T(s, fg, 11, FontWeight.Bold) }
@Composable fun Head(small: String, big: String) = Column(Modifier.padding(20.dp, 22.dp, 20.dp, 8.dp)) { T(small.uppercase(), Mu, 12); T(big, Tx, 26, FontWeight.Bold) }
@Composable fun Seg(opts: List<String>, sel: Int, on: (Int) -> Unit) =
    Row(Modifier.padding(16.dp, 8.dp).fillMaxWidth().clip(R16).background(S1).padding(4.dp), Arrangement.spacedBy(6.dp)) {
        opts.forEachIndexed { i, o ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (i == sel) Pr else Color.Transparent).clickable { on(i) }.padding(10.dp), Alignment.Center) {
                T(o, if (i == sel) On else Mu, 12, FontWeight.Bold)
            }
        }
    }

@Composable fun Qr(text: String, mod: Modifier) {
    val m = remember(text) {
        QRCodeWriter().encode(text.ifBlank { " " }, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L))
    }
    Canvas(mod.clip(RoundedCornerShape(16.dp)).background(Color.White)) {
        val c = size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) drawRect(Color.Black, Offset(x * c, y * c), Size(c + .5f, c + .5f))
    }
}

fun shareTextFile(ctx: Context, name: String, mime: String, content: String) {
    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
    val f = File(dir, name)
    f.writeText(content)
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, "Share $name"))
}

fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
}

// ---------- app shell ----------
enum class Dest(val label: String) { HOME("Handover"), TASKS("Tasks"), INBOX("Inbox"), REPORT("Report") }

@Composable fun QipApp(vm: QipVm = viewModel()) {
    var tab by remember { mutableStateOf(Dest.HOME) }
    var edit by remember { mutableStateOf<Handover?>(null) }
    var share by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(vm.profile.name.isBlank()) }
    BackHandler(share || edit != null || showProfile) {
        when {
            showProfile && vm.profile.name.isNotBlank() -> showProfile = false
            share -> share = false
            edit != null -> edit = null
            else -> showProfile = false
        }
    }
    Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding()) {
        when {
            showProfile -> ProfileScreen(vm) { showProfile = false }
            share -> ShareScreen(vm) { share = false }
            edit != null -> EditorScreen(vm, edit!!, { edit = null }, { edit = null; share = true })
            else -> {
                when (tab) {
                    Dest.HOME -> HomeScreen(vm, { edit = it }, { share = true }, { showProfile = true })
                    Dest.TASKS -> TasksScreen(vm)
                    Dest.INBOX -> InboxScreen(vm)
                    Dest.REPORT -> ReportScreen(vm)
                }
                Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).clip(RoundedCornerShape(14.dp)).background(S2).padding(6.dp)) {
                    Dest.values().forEach { t ->
                        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(if (t == tab) S3 else Color.Transparent).clickable { tab = t }.padding(14.dp, 9.dp)) { T(t.label, if (t == tab) Pr else Mu, 12) }
                    }
                }
            }
        }
    }
}

@Composable fun ProfileScreen(vm: QipVm, done: () -> Unit) {
    var name by remember { mutableStateOf(vm.profile.name) }
    val roles = listOf("Nurse", "Doctor", "Resident", "Intern", "Charge Nurse", "Other")
    var role by remember { mutableStateOf(vm.profile.role.ifBlank { "Nurse" }) }
    var roleOpen by remember { mutableStateOf(false) }
    var customRole by remember { mutableStateOf(if (role in roles) "" else role) }
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Who is using Baton", "Your profile")
        T("Used on handovers, acknowledgements, and the audit log. Stored on this device only.", Mu, 12)
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        T("Role", Mu, 12)
        Box {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(S2).clickable { roleOpen = true }.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(if (role == "Other" && customRole.isNotBlank()) customRole else role, Tx, 14)
                    Spacer(Modifier.weight(1f)); T("▾", Mu, 14)
                }
            }
            DropdownMenu(roleOpen, { roleOpen = false }) {
                roles.forEach { r -> DropdownMenuItem({ T(r) }, { role = r; roleOpen = false }) }
            }
        }
        if (role == "Other") {
            OutlinedTextField(customRole, { customRole = it }, Modifier.fillMaxWidth(), label = { Text("Specify role") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        Spacer(Modifier.height(8.dp))
        Btn("Save profile", enabled = name.trim().isNotBlank()) {
            val finalRole = if (role == "Other") customRole.trim().ifBlank { "Other" } else role
            vm.updateProfile(Profile(name.trim(), finalRole)); done()
        }
        T("Baton is a communication/QIP aid, not a medical record.", Mu, 11)
    }
}

// ---------- Ward picker ----------
@Composable fun WardPicker(vm: QipVm, onProfile: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var addWard by remember { mutableStateOf(false) }
    var newWardName by remember { mutableStateOf("") }
    var newWardType by remember { mutableStateOf("IPD") }
    var typeOpen by remember { mutableStateOf(false) }
    if (addWard) {
        AlertDialog(onDismissRequest = { addWard = false }, title = { Text("Add ward") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(newWardName, { newWardName = it }, label = { Text("Ward name (e.g. 6A, ICU-2)") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                T("Type", Mu, 12)
                Box {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(S2).clickable { typeOpen = true }.padding(14.dp)) {
                        Row { T(newWardType, Tx, 14); Spacer(Modifier.weight(1f)); T("▾", Mu, 14) }
                    }
                    DropdownMenu(typeOpen, { typeOpen = false }) {
                        listOf("ER","IPD","ICU","OR","Other").forEach { t -> DropdownMenuItem({ T(t) }, { newWardType = t; typeOpen = false }) }
                    }
                }
            }
        }, confirmButton = { TextButton({ if (newWardName.isNotBlank()) { vm.ensureWard(newWardName, newWardType); newWardName = ""; addWard = false } }) { Text("Add") } },
        dismissButton = { TextButton({ addWard = false }) { Text("Cancel") } })
    }
    Row(Modifier.padding(20.dp, 22.dp, 20.dp, 8.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            T("${vm.ward.type} · ${vm.meLabel}", Mu, 12)
            Box {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) { T(vm.ward.name, Tx, 26, FontWeight.Bold); T("  ▾", Pr, 22) }
                DropdownMenu(open, { open = false }) {
                    vm.wards.forEach { w -> DropdownMenuItem({ T("${w.name}  ·  ${w.type}") }, { vm.selectWard(w); open = false }) }
                    DropdownMenuItem({ T("+ Add ward", Pr, 14, FontWeight.Bold) }, { open = false; addWard = true })
                }
            }
        }
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(S2).clickable { onProfile() }.padding(10.dp, 8.dp)) { T("Profile", Mu, 12) }
    }
}

// ---------- Home ----------
@Composable fun HomeScreen(vm: QipVm, open: (Handover) -> Unit, share: () -> Unit, onProfile: () -> Unit) = Box(Modifier.fillMaxSize()) {
    Column {
        WardPicker(vm, onProfile)
        Seg(Shift.values().map { "${it.label} · ${it.range}" }, vm.shift.ordinal) { vm.selectShift(Shift.values()[it]) }
        val list = vm.items.filter { it.shift == vm.shift && it.ward == vm.ward.id }.sortedBy { it.bed }
        if (list.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("No handovers for this ward/shift yet", Mu, 14)
                Spacer(Modifier.height(6.dp)); T("Tap + Patient to create one.", Mu, 12)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 170.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.id }) { h ->
                    Card2(click = { open(h) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(S3), Alignment.Center) { T(h.bed, Tx, 14, FontWeight.Bold) }
                            Column(Modifier.weight(1f)) { T(h.patient, Tx, 15, FontWeight.Bold); T("Bed ${h.bed} · ${h.status.name.lowercase()}${h.givenBy?.let { " · $it" } ?: ""}", Mu, 12) }
                            Chip(h.sev.name.lowercase().replaceFirstChar { it.uppercase() }, h.sev.col())
                            h.triage?.let { Chip("ESI $it", Pr) }
                        }
                        Spacer(Modifier.height(8.dp)); T(h.sbar.s.ifBlank { "No situation yet" }, Tx, 13)
                        Spacer(Modifier.height(6.dp)); T("${h.tasks.count { !it.done }} open tasks · score ${h.score}/8 · v${h.version}", Mu, 11)
                    }
                }
            }
        }
    }
    Row(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp, 16.dp, 16.dp, 84.dp), Arrangement.spacedBy(10.dp)) {
        Btn("Share ⇪") { share() }
        Btn("＋ Patient") { open(Handover(java.time.LocalDate.now().toString(), vm.shift, vm.ward.id, "" , "")) }
    }
}

// ---------- SBAR editor ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun EditorScreen(vm: QipVm, start: Handover, back: () -> Unit, share: () -> Unit) {
    val ctx = LocalContext.current
    var h by remember { mutableStateOf(start) }
    var originalId by remember { mutableStateOf(start.id) }
    var k by remember { mutableStateOf(0) }
    var nt by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = start.bed.isEmpty() && start.status == Status.DRAFT && start.version == 1
    val cols = listOf(CS, CB, CA, CR)
    val names = listOf("Situation", "Background", "Assessment", "Recommendation")
    val hints = listOf("What is happening right now?", "Context that led here (hx, meds, code status, lines)", "What do I think the problem is?", "What do you want done? Include an if-then for watch/unstable patients.")
    val txt = listOf(h.sbar.s, h.sbar.b, h.sbar.a, h.sbar.r)[k]
    fun set(v: String) { h = h.copy(sbar = when (k) { 0 -> h.sbar.copy(s = v); 1 -> h.sbar.copy(b = v); 2 -> h.sbar.copy(a = v); else -> h.sbar.copy(r = v) }) }

    if (confirmDelete) {
        AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("Delete handover?") },
            text = { Text("Delete Bed ${h.bed.ifBlank { "?" }} (${h.patient.ifBlank { "unnamed" }}) for ${h.shift.label}. This removes it from this device.") },
            confirmButton = { TextButton({ vm.delete(h.copy(bed = h.bed)); vm.delete(start); confirmDelete = false; back() }) { Text("Delete", color = CS) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
    }

    var wardOpen by remember { mutableStateOf(false) }
    val templates = listOf(
        "S: 67M Bed 12, sepsis day 2, BP 95/60, on norad 0.05.",
        "B: Admitted 2 days ago for pneumonia. PMH: HTN, DM. Allergies: NKDA. Full code.",
        "A: BP borderline, lactate trending down. I think septic shock improving but still fragile.",
        "R: Repeat lactate 18:00, monitor MAP q1h. If MAP < 65 or urine < 0.5 mL/kg/hr, call ICU/doctor."
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(back) { Text("←") }
            T("${h.shift.label} shift · ${vm.meLabel}", Mu, 12, FontWeight.Normal)
            Spacer(Modifier.weight(1f))
            if (!isNew || vm.items.any { it.id == h.id }) TextButton({ confirmDelete = true }) { Text("Delete", color = CS) }
        }
        // Ward selector (dropdown) + shift label
        T("Ward", Mu, 12)
        Box(Modifier.padding(bottom = 8.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(S2).clickable { wardOpen = true }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val wn = vm.wards.firstOrNull { it.id == h.ward }?.name ?: h.ward.ifBlank { "Select ward" }
                    T(wn, Tx, 14); Spacer(Modifier.weight(1f)); T("▾", Mu, 14)
                }
            }
            DropdownMenu(wardOpen, { wardOpen = false }) {
                vm.wards.forEach { w -> DropdownMenuItem({ T("${w.name}  ·  ${w.type}") }, { h = h.copy(ward = w.id); vm.selectWard(w); wardOpen = false }) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(h.bed, { h = h.copy(bed = it.trim()) }, Modifier.weight(1f), label = { Text("Bed") }, singleLine = true, shape = RoundedCornerShape(14.dp))
            OutlinedTextField(h.patient, { h = h.copy(patient = it) }, Modifier.weight(2f), label = { Text("Patient") }, singleLine = true, shape = RoundedCornerShape(14.dp))
        }
        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) { Sev.values().forEach { s -> FilterChip(selected = h.sev == s, onClick = { h = h.copy(sev = s) }, label = { Text(s.name.lowercase()) }, shape = RoundedCornerShape(12.dp)) } }
        if ((vm.wards.firstOrNull { it.id == h.ward }?.type ?: "") == "ER" || h.ward == "ER") Row(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) { (1..5).forEach { n -> FilterChip(selected = h.triage == n, onClick = { h = h.copy(triage = n) }, label = { Text("ESI $n") }, shape = RoundedCornerShape(12.dp)) } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            "SBAR".forEachIndexed { i, c ->
                val missing = when (i) { 0 -> h.sbar.s.isBlank(); 3 -> h.rNeedsIf() && !h.sbar.r.contains("if", true); else -> false }
                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (i == k) cols[i] else S1).clickable { k = i }.padding(10.dp), Alignment.Center) {
                    T("$c${if (missing) " ·" else ""}", if (i == k) On else Mu, 18, FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(12.dp)); T(names[k], cols[k], 18, FontWeight.Bold); T(hints[k], Mu, 12)
        OutlinedTextField(txt, { set(it) }, Modifier.fillMaxWidth().heightIn(min = 130.dp).padding(top = 8.dp), shape = RoundedCornerShape(14.dp),
            placeholder = { Text("Type ${names[k].lowercase()} here…", color = Mu) })
        Spacer(Modifier.height(8.dp))
        Card2 {
            T("Example (tap to use)", Mu, 11, FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            T(templates[k], Mu, 12)
            TextButton({ if (txt.isBlank()) set(templates[k].substringAfter(": ").trim()) }) { Text("Use example") }
        }
        if (k == 3) {
            Spacer(Modifier.height(8.dp))
            T("Tasks / if-then actions", Mu, 12)
            h.tasks.forEach { t -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(t.done, { h = h.copy(tasks = h.tasks.map { x -> if (x.id == t.id) x.copy(done = !x.done) else x }) }); T(t.text, if (t.done) Mu else Tx) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(nt, { nt = it }, Modifier.weight(1f), placeholder = { Text("Add task / if-then") })
                TextButton({ if (nt.isNotBlank()) { h = h.copy(tasks = h.tasks + Task(text = nt.trim(), from = h.shift)); nt = "" } }) { Text("Add") }
            }
            if (h.bed.isNotBlank()) {
                TextButton({
                    val carried = vm.carryForward(h)
                    val added = carried.tasks.size - h.tasks.size
                    h = carried
                    msg = if (added > 0) "Carried $added open task(s) from previous handover" else "No unfinished tasks to carry forward"
                }) { Text("Carry forward unfinished tasks") }
            }
        }
        if (msg.isNotBlank()) { Spacer(Modifier.height(6.dp)); T(msg, if (msg.contains("required", true) || msg.contains("must", true)) CS else CA, 12) }
        Spacer(Modifier.height(10.dp)); T("Completeness ${h.score}/8  ·  v${h.version}  ·  ${h.status.name.lowercase()}", Mu, 12)
        if (h.givenBy != null) T("Given by ${h.givenBy}  ${h.givenAt?.let { fmt(it) } ?: ""}", Mu, 11)
        if (h.receivedBy != null) T("Received by ${h.receivedBy}${if (h.readBack) " (read-back ✓)" else ""}", Mu, 11)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                val ok = vm.save(h, originalId)
                if (ok) { originalId = h.id; Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show(); back() } else msg = "Bed and a valid ward are required"
            }, Modifier.weight(1f), enabled = h.bed.isNotBlank()) { Text("Save draft") }
            Button({
                val err = vm.give(h, originalId)
                if (err != null) { msg = err; if (err.contains("Situation")) k = 0; if (err.contains("Recommendation") || err.contains("if-then")) k = 3 }
                else { originalId = h.id; msg = ""; share() }
            }, Modifier.weight(1f), enabled = h.bed.isNotBlank() && h.patient.isNotBlank()) { Text("Give & share") }
        }
        Spacer(Modifier.height(6.dp))
        T("Communication aid only — not a medical record.", Mu, 11)
        Spacer(Modifier.height(16.dp))
    }
}

// ---------- Tasks ----------
@Composable fun TasksScreen(vm: QipVm) = Column {
    Head("From the R in SBAR", "Tasks")
    val items = vm.items.filter { it.shift == vm.shift && it.ward == vm.ward.id }
    val tasks = items.flatMap { h -> h.tasks.map { h to it } }
    if (tasks.isEmpty()) {
        Column(Modifier.padding(24.dp)) { T("No tasks for ${vm.ward.name} · ${vm.shift.label}.", Mu, 13); Spacer(Modifier.height(6.dp)); T("Add tasks in the SBAR editor (Recommendation).", Mu, 12) }
    } else {
        LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 120.dp)) {
            items(tasks, key = { it.second.id }) { (h, t) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    Checkbox(t.done, { vm.toggle(h, t) })
                    Column { T(t.text, if (t.done) Mu else Tx); T("Bed ${h.bed} · ${h.shift.label}${t.from?.let { " · carried from ${it.label}" } ?: ""}", Mu, 11) }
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
    var scanProg by remember { mutableStateOf(0 to 0) }
    val ctx = LocalContext.current
    var pendingAck by remember { mutableStateOf<Handover?>(null) }

    if (pendingAck != null) {
        val h = pendingAck!!
        AlertDialog(onDismissRequest = { pendingAck = null }, title = { Text("Read-back confirmation") },
            text = { Text("Confirm you received and read back the handover for Bed ${h.bed} (${h.patient}).\n\nS: ${h.sbar.s.take(120)}\nR: ${h.sbar.r.take(120)}") },
            confirmButton = { TextButton({ vm.acknowledge(h, true); pendingAck = null; msg = "Acknowledged with read-back" }) { Text("Acknowledge + read-back ✓") } },
            dismissButton = { TextButton({ vm.acknowledge(h, false); pendingAck = null; msg = "Acknowledged (no read-back)" }) { Text("Acknowledge only") } })
    }

    LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Head("Received offline", "Inbox") }
        item { T("Scan the sender's QR code, or paste a payload. Read-back is recorded on acknowledge.", Mu, 12, FontWeight.Normal) }
        if (vm.inbox.isEmpty() && vm.conflicts.isEmpty()) {
            item { Card2 { T("No incoming handovers.", Mu, 13); T("Use Scan QR or paste a payload below.", Mu, 12) } }
        }
        items(vm.inbox.toList(), key = { "in-${it.id}-${it.version}" }) { h ->
            Card2 {
                T("${h.ward} · ${h.shift.label} · Bed ${h.bed} · ${h.patient}", Tx, 14, FontWeight.Bold)
                T("from ${h.givenBy ?: "unknown"} · v${h.version} · ${fmt(h.givenAt ?: 0L)}", Mu, 12)
                T("S: ${h.sbar.s.take(90)}", Mu, 12)
                T("R: ${h.sbar.r.take(90)}", Mu, 12)
                Row {
                    TextButton({ pendingAck = h }) { Text("Review & acknowledge") }
                }
            }
        }
        items(vm.conflicts.toList(), key = { "cf-${it.first.id}-${it.second.version}" }) { pair ->
            Card2 {
                T("Conflict · Bed ${pair.first.bed} (${pair.first.ward} ${pair.first.shift.label})", CB, 14, FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                T("Mine: v${pair.first.version} · ${pair.first.status} · ${pair.first.givenBy ?: "-"}", Mu, 12)
                T("  S: ${pair.first.sbar.s.take(80)}", Mu, 11); T("  R: ${pair.first.sbar.r.take(80)}", Mu, 11)
                Spacer(Modifier.height(6.dp))
                T("Theirs: v${pair.second.version} · ${pair.second.status} · ${pair.second.givenBy ?: "-"}", Mu, 12)
                T("  S: ${pair.second.sbar.s.take(80)}", Mu, 11); T("  R: ${pair.second.sbar.r.take(80)}", Mu, 11)
                Row {
                    TextButton({ vm.resolve(pair, pair.first) }) { Text("Keep mine v${pair.first.version}") }
                    TextButton({ vm.resolve(pair, pair.second) }) { Text("Take theirs v${pair.second.version}") }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(if (scan) "Stop scan" else "Scan QR") { scan = !scan; if (!scan) { asm.reset(); scanProg = 0 to 0 } }
                OutlinedButton({ val t = vm.payload(vm.shift); copyText(ctx, "payload", t); msg = "Your ${vm.shift.label} payload copied" }) { Text("Copy my payload") }
            }
            if (scan) {
                Spacer(Modifier.height(8.dp))
                T("Point camera at sender's QR. Keep it steady; frames auto-advance.", Mu, 12)
                if (scanProg.second > 0) T("Frames: ${scanProg.first}/${scanProg.second}", Pr, 12, FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                QrScanner(Modifier.fillMaxWidth().height(260.dp).clip(R16)) { value ->
                    val full = asm.add(value)
                    scanProg = asm.progress()
                    if (full != null) {
                        msg = vm.import(full)
                        asm.reset(); scanProg = 0 to 0; scan = false
                    } else if (!value.startsWith("QIP1:")) {
                        // single QR containing raw payload
                        val res = vm.import(value)
                        if (!res.contains("Invalid")) {
                            msg = res; asm.reset(); scanProg = 0 to 0; scan = false
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(p, { p = it }, Modifier.fillMaxWidth(), label = { Text("Paste payload (fallback)") }, minLines = 2)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Import") { if (p.isNotBlank()) { msg = vm.import(p); p = "" } }
                OutlinedButton({ asm.reset(); scanProg = 0 to 0; msg = "Scanner reset" }) { Text("Reset scan") }
            }
            if (msg.isNotBlank()) T(msg, if (msg.contains("Invalid") || msg.contains("Conflict")) CS else CA, 12)
        }
    }
}

// ---------- QR scanner (CameraX + ML Kit) ----------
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
    val scanner = remember { BarcodeScanning.getClient() }
    DisposableEffect(Unit) { onDispose { try { scanner.close() } catch (_: Exception) {}; executor.shutdown() } }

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
                    val media = imageProxy.image
                    if (media != null) {
                        val now = System.currentTimeMillis()
                        if (now - last > 250) {
                            val img = InputImage.fromMediaImage(media, imageProxy.imageInfo.rotationDegrees)
                            scanner.process(img).addOnSuccessListener { codes ->
                                codes.firstOrNull()?.rawValue?.let { v -> last = now; onValue(v) }
                            }.addOnCompleteListener { imageProxy.close() }
                        } else imageProxy.close()
                    } else imageProxy.close()
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(c))
        previewView
    }, modifier = modifier)
}

// ---------- Report + Log ----------
@Composable fun ReportScreen(vm: QipVm) {
    var t by remember { mutableStateOf(0) }
    val ctx = LocalContext.current
    Column {
        Head("QIP · this device", "Report"); Seg(listOf("Summary", "Log"), t) { t = it }
        if (t == 1) LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ shareTextFile(ctx, "baton-audit-log.csv", "text/csv", vm.logCsv()) }) { Text("Export log CSV") }
                    OutlinedButton({ shareTextFile(ctx, "baton-report.txt", "text/plain", vm.reportText()) }) { Text("Share report") }
                }
                Spacer(Modifier.height(8.dp))
                T("Audit log is append-only (hash-chained) and stored on this device.", Mu, 11)
                Spacer(Modifier.height(8.dp))
            }
            if (vm.log.isEmpty()) item { T("No log entries yet.", Mu, 12) }
            items(vm.log.reversed(), key = { "${it.ts}-${it.hash}" }) { e -> T("${fmt(e.ts)}  ${e.text}  #${e.hash}", Mu, 12) }
        } else Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val n = vm.items.size.coerceAtLeast(1)
            val rows = listOf(
                Triple("Situation", CS, { h: Handover -> sec(h.sbar.s) }), Triple("Background", CB, { h: Handover -> sec(h.sbar.b) }),
                Triple("Assessment", CA, { h: Handover -> sec(h.sbar.a) }), Triple("Recommendation", CR, { h: Handover -> sec(h.sbar.r, true) }))
            val avgs = rows.map { r -> vm.items.sumOf { r.third(it) } / n.toFloat() }
            Card2 {
                T("Avg completeness", Mu, 12); T("%.1f / 8".format(vm.items.sumOf { it.score } / n.toFloat()), Tx, 40, FontWeight.Bold)
                rows.forEachIndexed { i, r ->
                    Spacer(Modifier.height(10.dp)); T("${r.first}  %.1f/2".format(avgs[i]), r.second, 12)
                    LinearProgressIndicator({ (avgs[i] / 2f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)), r.second, S3)
                }
            }
            val given = vm.items.count { it.status != Status.DRAFT }.coerceAtLeast(1)
            val rcv = vm.items.filter { it.status == Status.RECEIVED }
            Card2 {
                T("Acknowledged ${100 * rcv.size / given}%  ·  Read-back ${100 * rcv.count { it.readBack } / rcv.size.coerceAtLeast(1)}%", Tx, 14, FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Shift.values().forEach { s -> val l = vm.items.filter { it.shift == s }; if (l.isNotEmpty()) T("${s.label}: %.1f/8 over ${l.size} handovers".format(l.sumOf { it.score } / l.size.toFloat()), Mu, 12) }
                Spacer(Modifier.height(6.dp))
                vm.wards.forEach { w -> val l = vm.items.filter { it.ward == w.id }; if (l.isNotEmpty()) T("${w.name}: %.1f/8 over ${l.size}".format(l.sumOf { it.score } / l.size.toFloat()), Mu, 12) }
            }
            val tips = listOf("Make a one-line situation mandatory before Give.", "Add code status / allergies / key meds to Background.", "Require a working impression, not just 'stable'.", "Require an if-then contingency for every unstable/watch patient.")
            val weak = avgs.indexOf(avgs.min())
            Card2 { T("How to improve", CB, 14, FontWeight.Bold); T("${rows[weak].first} is your weakest section. ${tips[weak]}", Tx, 13) }
            Card2 {
                T("Export / share (QIP)", Tx, 14, FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ shareTextFile(ctx, "baton-qip-report.csv", "text/csv", vm.reportCsv()) }) { Text("Export report CSV") }
                    OutlinedButton({ shareTextFile(ctx, "baton-audit-log.csv", "text/csv", vm.logCsv()) }) { Text("Export log CSV") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ shareTextFile(ctx, "baton-qip-report.txt", "text/plain", vm.reportText()) }) { Text("Share full report (text)") }
                Spacer(Modifier.height(6.dp)); T("Includes completeness, acknowledge/read-back, and audit log.", Mu, 11)
            }
            T("Baton is a communication/QIP aid, not a medical record. Data stays on this device.", Mu, 11)
        }
    }
}

// ---------- Share (QR + Nearby) ----------
@Composable fun ShareScreen(vm: QipVm, back: () -> Unit) {
    val ctx = LocalContext.current
    var m by remember { mutableStateOf(0) }
    val payload = remember(vm.shift, vm.ward.id, vm.items.size, vm.items.sumOf { it.version }) { vm.payload(vm.shift) }
    val frames = remember(payload) { vm.frames(payload) }
    var showMulti by remember { mutableStateOf(false) }
    var i by remember { mutableStateOf(0) }
    LaunchedEffect(frames, showMulti) { i = 0; while (showMulti && frames.size > 1) { delay(900); i = (i + 1) % frames.size } }
    val nearby = rememberNearby(vm)

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) { TextButton(back) { Text("←") }; T("Share ${vm.ward.name} · ${vm.shift.label}", Tx, 18, FontWeight.Bold) }
        Seg(listOf("QR code", "Nearby (offline)"), m) { m = it }
        if (m == 0) Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Qr(if (showMulti) frames[i % frames.size] else payload, Modifier.padding(16.dp).size(280.dp))
            if (showMulti && frames.size > 1) {
                T("Frame ${i % frames.size + 1} of ${frames.size} (for older receivers)", Mu, 12)
                TextButton({ showMulti = false; i = 0 }) { Text("Show single QR") }
            } else {
                T("Scan this QR to receive the handover.", Mu, 12)
                if (frames.size > 1) TextButton({ showMulti = true }) { Text("Large payload: use multi-frame mode") }
            }
            Spacer(Modifier.height(10.dp))
            T("Payload ${payload.length} chars${if (frames.size > 1) " · ${frames.size} frames available" else ""}", Mu, 11)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton({ copyText(ctx, "payload", payload) }) { Text("Copy payload") }
                OutlinedButton({ shareTextFile(ctx, "baton-${vm.ward.id}-${vm.shift.name}.txt", "text/plain", payload) }) { Text("Share payload") }
            }
            Spacer(Modifier.height(12.dp))
            T("No internet/server needed. Use Nearby for direct device-to-device send.", Mu, 11)
        } else Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Nearby Connections (offline Wi‑Fi Direct / BT)", Tx, 14, FontWeight.Bold)
            T("Both devices open this screen. One advertises, the other discovers & connects, then send.", Mu, 12)
            T("Status: ${nearby.status}", if (nearby.status.contains("error", true) || nearby.status.contains("denied", true)) CS else CA, 12)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(if (nearby.advertising) "Stop advertising" else "Advertise") { nearby.toggleAdvertise() }
                OutlinedButton({ nearby.toggleDiscover() }) { Text(if (nearby.discovering) "Stop discover" else "Discover") }
            }
            if (nearby.endpoints.isNotEmpty()) {
                T("Nearby devices:", Tx, 13, FontWeight.Bold)
                nearby.endpoints.forEach { (id, name) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(name, Tx, 13); Spacer(Modifier.weight(1f))
                        TextButton({ nearby.connect(id) }) { Text("Connect") }
                    }
                }
            }
            if (nearby.connected.isNotEmpty()) {
                T("Connected:", Tx, 13, FontWeight.Bold)
                nearby.connected.forEach { (id, name) -> T("• $name", Mu, 12) }
                Spacer(Modifier.height(6.dp))
                Btn("Send ${vm.shift.label} handovers") { nearby.send(payload) }
            }
            OutlinedButton({ nearby.stopAll() }) { Text("Stop Nearby") }
            T("If Nearby fails (permissions/radio), use QR or copy payload — they work fully offline.", Mu, 11)
        }
    }
}

private class NearbyState(
    val status: String, val advertising: Boolean, val discovering: Boolean,
    val endpoints: List<Pair<String, String>>, val connected: List<Pair<String, String>>,
    val toggleAdvertise: () -> Unit, val toggleDiscover: () -> Unit,
    val connect: (String) -> Unit, val send: (String) -> Unit, val stopAll: () -> Unit
)

@Composable private fun rememberNearby(vm: QipVm): NearbyState {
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
                val res = vm.import(msg)
                status = "Received: $res"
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
