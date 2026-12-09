package com.qip.sbar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable fun QipApp(vm: QipVm = viewModel()) {
    var tab by remember { mutableStateOf(Dest.HOME) }
    var edit by remember { mutableStateOf<Handover?>(null) }
    var share by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    val day by vm.day.collectAsState()
    val needProfile = vm.ready && vm.profile.name.isBlank()
    val openTasks = day.filter { it.ward == vm.ward?.id && it.shift == vm.shift }.sumOf { it.openTasks }

    BackHandler(share || edit != null || (showProfile && !needProfile)) {
        when { share -> share = false; edit != null -> edit = null; else -> showProfile = false }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg2, Bg)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            when {
                !vm.ready -> Box(Modifier.fillMaxSize(), Alignment.Center) { BatonLogo(84.dp) }
                needProfile || showProfile -> ProfileScreen(vm, needProfile) { showProfile = false }
                share -> ShareScreen(vm) { share = false }
                edit != null -> EditorScreen(vm, edit!!, { edit = null }, { edit = null; share = true })
                else -> {
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            Dest.HOME -> HomeScreen(vm, { edit = it }, { share = true }, { showProfile = true })
                            Dest.TASKS -> TasksScreen(vm)
                            Dest.INBOX -> InboxScreen(vm)
                            Dest.REPORT -> ReportScreen(vm)
                        }
                    }
                    Dock(tab, mapOf(Dest.INBOX to vm.inbox.size + vm.conflicts.size, Dest.TASKS to openTasks)) { tab = it }
                }
            }
        }
    }
}

// ---------- Profile (name, role and WHICH SHIFT YOU WORK) ----------
@Composable fun ProfileScreen(vm: QipVm, first: Boolean, done: () -> Unit) {
    val roles = listOf("Doctor", "Resident", "Intern", "Nurse", "Charge nurse", "Other")
    val r0 = vm.profile.role
    var name by remember { mutableStateOf(vm.profile.name) }
    var role by remember { mutableStateOf(if (r0 in roles) r0 else if (r0.isBlank()) "Doctor" else "Other") }
    var custom by remember { mutableStateOf(if (r0 in roles || r0.isBlank()) "" else r0) }
    var shift by remember { mutableStateOf(if (first) Shifts.current() else vm.profile.shift) }
    val blurb = mapOf(Shift.DAY to "Morning team. You receive Night's handover.", Shift.EVENING to "You receive Day, then hand over to Night.", Shift.NIGHT to "You receive Day + Evening, then hand over to Day.")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BatonLogo(64.dp)
        T(if (first) "Welcome to Baton" else "Your profile", Tx, 28, FontWeight.Bold)
        T("Used on handovers, acknowledgements and the audit log. Stored on this device only.", Mu, 13)
        Field(name, { name = it }, "Your name", Modifier.fillMaxWidth())
        Cap("Role")
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { roles.forEach { r -> Pill(r, role == r) { role = r } } }
        if (role == "Other") Field(custom, { custom = it }, "Specify role", Modifier.fillMaxWidth())
        Cap("Which shift are you on?")
        Shift.values().forEach { s ->
            val sel = shift == s
            Panel(click = { shift = s }, mod = Modifier.border(1.dp, if (sel) Pr else Color(0x00000000), Shapes18)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T("${s.label} · ${s.range}", if (sel) Pr else Tx, 16, FontWeight.Bold); T(blurb[s] ?: "", Mu, 12) }
                    if (sel) T("✓", Pr, 20, FontWeight.Bold)
                }
            }
        }
        T("This is the shift Baton opens on. You can still view any shift from the Handover tab.", Mu, 12)
        Btn("Save", Modifier.fillMaxWidth(), enabled = name.trim().isNotBlank()) {
            vm.updateProfile(Profile(name.trim(), if (role == "Other") custom.trim().ifBlank { "Other" } else role, shift)); done()
        }
        if (!first) Ghost("Cancel", Modifier.fillMaxWidth()) { done() }
        T("Baton is a communication/QIP aid, not a medical record.", Mu, 11)
    }
}

// ---------- Home ----------
@Composable fun AddWardDialog(vm: QipVm, close: () -> Unit) {
    var name by remember { mutableStateOf("") }; var type by remember { mutableStateOf("IPD") }
    AlertDialog(
        onDismissRequest = close, title = { Text("Add ward") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Field(name, { name = it }, "Ward name (e.g. Medicine 4B)"); Picker("Type", type, listOf("ER", "IPD", "ICU", "OR", "Other")) { type = it } } },
        confirmButton = { TextButton({ if (name.isNotBlank()) { vm.addWard(name, type); close() } }) { Text("Add") } },
        dismissButton = { TextButton(close) { Text("Cancel") } }
    )
}

@Composable fun HomeHeader(vm: QipVm, onProfile: () -> Unit, onAddWard: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(20.dp, 16.dp, 20.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Cap("${vm.ward?.type ?: "Baton"} · ${vm.profile.role}")
            Box {
                Row(Modifier.clickable { open = true }, verticalAlignment = Alignment.CenterVertically) { T(vm.ward?.name ?: "Select ward", Tx, 28, FontWeight.Bold, max = 1); T("  ▾", Pr, 20) }
                DropdownMenu(open, { open = false }) {
                    vm.wards.forEach { w -> DropdownMenuItem({ T("${w.name}  ·  ${w.type}") }, { vm.selectWard(w); open = false }) }
                    DropdownMenuItem({ T("+ Add ward", Pr, 14, FontWeight.Bold) }, { open = false; onAddWard() })
                }
            }
        }
        Avatar(vm.profile.name) { onProfile() }
    }
}

@Composable fun PatientCard(h: Handover, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(Shapes18).background(Brush.verticalGradient(listOf(S2, S1)))
            .border(1.dp, Line.copy(alpha = .7f), Shapes18).clickable(onClick = click)
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(h.sev.col()))
        Column(Modifier.weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(42.dp).clip(R14).background(S3), Alignment.Center) { T(h.bed, Tx, 14, FontWeight.Bold, max = 1) }
                Column(Modifier.weight(1f)) { T(h.patient, Tx, 15, FontWeight.Bold, max = 1); T(statusLine(h), Mu, 12, max = 1) }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) { Chip(h.sev.title(), h.sev.col()); h.triage?.let { Chip("ESI $it", Pr) } }
            }
            T(h.sbar.s.ifBlank { "No situation yet" }, if (h.sbar.s.isBlank()) Mu else Tx, 13, max = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SbarDots(h); T("${h.openTasks} open", Mu, 11); Spacer(Modifier.weight(1f)); T("${h.score}/8 · v${h.version}", Mu, 11)
            }
        }
    }
}

@Composable fun HomeScreen(vm: QipVm, open: (Handover) -> Unit, share: () -> Unit, onProfile: () -> Unit) {
    val day by vm.day.collectAsState()
    var addWard by remember { mutableStateOf(false) }
    if (addWard) AddWardDialog(vm) { addWard = false }
    val w = vm.ward
    val wardDay = day.filter { it.ward == w?.id }
    val list = wardDay.filter { it.shift == vm.shift }.sortedWith(compareBy<Handover>({ it.bed.toIntOrNull() ?: Int.MAX_VALUE }, { it.bed }))

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            HomeHeader(vm, onProfile) { addWard = true }
            DayStrip(vm)
            ShiftTabs(vm, Shift.values().associateWith { s -> wardDay.count { it.shift == s } })
            when {
                w == null -> Empty("Add your ward", "Choose the ward or ER you hand over for. Everything stays on this device.", "Add ward") { addWard = true }
                list.isEmpty() -> Empty("No handovers for ${vm.shift.label}", if (vm.date == Shifts.date()) "Tap ＋ Patient to start this shift's handover." else "Nothing was recorded for this shift on this day.")
                else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Stat("${list.size}", "Patients", Tx, Modifier.weight(1f))
                            Stat("${list.count { it.sev != Sev.STABLE }}", "Need attention", CB, Modifier.weight(1f))
                            Stat("${list.sumOf { it.openTasks }}", "Open tasks", CA, Modifier.weight(1f))
                        }
                    }
                    items(list, key = { it.id }) { h -> PatientCard(h) { open(h) } }
                }
            }
        }
        if (w != null) Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Ghost("Share ⇪") { share() }
            Btn("＋ Patient") { open(Handover(vm.date.toString(), vm.shift, w.id, "", "")) }
        }
    }
}
