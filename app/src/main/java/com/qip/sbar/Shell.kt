package com.qip.sbar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    Box(Modifier.fillMaxSize().background(Bg).glowBackdrop(Pr, 1f)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            when {
                !vm.ready -> Box(Modifier.fillMaxSize(), Alignment.Center) { BatonLogo(84.dp) }
                needProfile || showProfile -> ProfileScreen(vm, needProfile) { showProfile = false }
                share -> ShareScreen(vm) { share = false }
                edit != null -> EditorScreen(vm, edit!!, { edit = null }, { edit = null; share = true })
                else -> {
                    Box(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxSize()) {
                            when (tab) {
                                Dest.HOME -> HomeScreen(vm, { edit = it }, { share = true }, { showProfile = true })
                                Dest.TASKS -> TasksScreen(vm)
                                Dest.INBOX -> InboxScreen(vm)
                                Dest.REPORT -> ReportScreen(vm)
                            }
                        }
                        Box(Modifier.align(Alignment.BottomCenter)) {
                            Dock(tab, mapOf(Dest.INBOX to vm.inbox.size + vm.conflicts.size, Dest.TASKS to openTasks)) { tab = it }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, sub: String? = null, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = { BottomSheetDefaults.DragHandle(color = Mu) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp, 0.dp, 20.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T(title, Tx, 20, FontWeight.Bold)
            sub?.let { T(it, Mu, 13) }
            content()
        }
    }
}

// ---------- Profile (name, role and WHICH SHIFT YOU WORK) ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ProfileScreen(vm: QipVm, first: Boolean, done: () -> Unit) {
    val roles = listOf("Doctor", "Resident", "Intern", "Nurse", "Charge nurse", "Other")
    val r0 = vm.profile.role
    var name by remember { mutableStateOf(vm.profile.name) }
    var role by remember { mutableStateOf(if (r0 in roles) r0 else if (r0.isBlank()) "Doctor" else "Other") }
    var custom by remember { mutableStateOf(if (r0 in roles || r0.isBlank()) "" else r0) }
    var shift by remember { mutableStateOf(if (first) Shifts.current() else vm.profile.shift) }
    var roleSheet by remember { mutableStateOf(false) }
    val blurb = mapOf(Shift.DAY to "Morning team. You receive Night's handover.", Shift.EVENING to "You receive Day, then hand over to Night.", Shift.NIGHT to "You receive Day + Evening, then hand over to Day.")

    if (roleSheet) Sheet("Role", "Choose your role. This appears on handovers and the audit log.", { roleSheet = false }) {
        roles.forEach { r ->
            val sel = role == r
            Panel(click = { role = r; roleSheet = false }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(r, if (sel) Pr else Tx, 15, FontWeight.Bold, mod = Modifier.weight(1f))
                    if (sel) T("✓", Pr, 18, FontWeight.Bold)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BatonLogo(64.dp)
        T(if (first) "Welcome to Baton" else "Your profile", Tx, 28, FontWeight.Bold)
        T("Used on handovers, acknowledgements and the audit log. Stored on this device only.", Mu, 13)
        Field(name, { name = it }, "Your name", Modifier.fillMaxWidth())
        Cap("Role")
        Row(Modifier.fillMaxWidth().clip(R14).background(S1).border(1.dp, Line, R14).tap { roleSheet = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            T(role, Tx, 15, mod = Modifier.weight(1f)); T("▾", Mu, 16)
        }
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

// ---------- Ward sheets ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AddWardSheet(vm: QipVm, close: () -> Unit) {
    var name by remember { mutableStateOf("") }; var type by remember { mutableStateOf("ER") }
    val types = listOf("ER", "IPD", "ICU", "OR", "Other")
    Sheet("Add ward", "Create a ward for handovers. You can remove it later from the ward list.", close) {
        Field(name, { name = it }, "Ward name (e.g. Emergency)", Modifier.fillMaxWidth())
        Cap("Type")
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { types.forEach { t -> Pill(t, type == t) { type = t } } }
        Btn("Add ward", Modifier.fillMaxWidth(), enabled = name.trim().isNotBlank()) { vm.addWard(name, type); close() }
        Ghost("Cancel", Modifier.fillMaxWidth()) { close() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun WardPickerSheet(vm: QipVm, onDismiss: () -> Unit, onAdd: () -> Unit) {
    var pendingDelete by remember { mutableStateOf<Ward?>(null) }
    val del = pendingDelete
    if (del != null) {
        Sheet("Remove ward?", "Remove \"${del.name}\" from the ward list. Existing handovers will NOT be deleted and will show as \"Unknown ward\".", { pendingDelete = null }) {
            T("This only removes the ward from the list. Handovers, reports and exports keep their data.", Mu, 13)
            Btn("Remove ward", Modifier.fillMaxWidth()) { vm.deleteWard(del); pendingDelete = null }
            Ghost("Keep ward", Modifier.fillMaxWidth()) { pendingDelete = null }
        }
        return
    }
    Sheet("Ward", "Select a ward. Removed wards stay in history as \"Unknown ward\".", onDismiss) {
        vm.wards.forEach { w ->
            val sel = vm.ward?.id == w.id
            Row(Modifier.fillMaxWidth().clip(R14).background(if (sel) Pr.copy(alpha = .12f) else S1).border(1.dp, if (sel) Pr else Line, R14).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).tap { vm.selectWard(w); onDismiss() }) {
                    T(w.name, if (sel) Pr else Tx, 15, FontWeight.Bold)
                    T(w.type, Mu, 12)
                }
                Box(Modifier.clip(CircleShape).background(S2).tap { pendingDelete = w }.padding(10.dp, 6.dp)) { T("Remove", CS, 12, FontWeight.Bold) }
            }
        }
        if (vm.wards.isEmpty()) T("No saved wards. Add ER or another ward to start.", Mu, 13)
        Btn("Add ward", Modifier.fillMaxWidth()) { onDismiss(); onAdd() }
    }
}

/** Compact Stream hero: greeting eyebrow, display title (ward picker), one line of context and the two actions. */
@Composable fun HomeHeader(vm: QipVm, count: Int, attention: Int, onProfile: () -> Unit, onPickWard: () -> Unit, onNew: () -> Unit, onShare: () -> Unit) {
    val hr = java.time.LocalTime.now().hour
    val greet = when { hr < 12 -> "Good morning"; hr < 18 -> "Good afternoon"; else -> "Good evening" }
    val first = vm.profile.name.trim().substringBefore(' ')
    val wardName = vm.ward?.name ?: "Select ward"
    Column(Modifier.fillMaxWidth().padding(24.dp, 16.dp, 24.dp, 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.height(44.dp).clip(CircleShape).background(S2).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Pr)); T("Baton", Tx, 16, FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f)); Avatar(vm.profile.name) { onProfile() }
        }
        Spacer(Modifier.height(18.dp))
        T(listOf(greet + if (first.isNotBlank()) ", $first" else "", vm.ward?.type ?: "").filter { it.isNotBlank() }.joinToString(" · "), Mu, 14, FontWeight.Medium)
        Row(Modifier.tap { onPickWard() }.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(wardName, style = MaterialTheme.typography.displaySmall, color = Tx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            T("  ▾", Pr, 22)
        }
        if (vm.ward != null) {
            T("${vm.shift.label} shift · $count patient${if (count == 1) "" else "s"} · $attention need attention", Mu, 14, mod = Modifier.padding(top = 6.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("＋ Patient") { onNew() }; Ghost("Share ⇪") { onShare() } }
        } else {
            T("Add a ward to start handovers. Existing handovers remain available in history.", Mu, 14, mod = Modifier.padding(top = 6.dp, bottom = 16.dp))
            Btn("Add ward") { onPickWard() }
        }
    }
}

@Composable fun PatientCard(h: Handover, wardName: String, mod: Modifier = Modifier, click: () -> Unit) {
    Column(mod.fillMaxWidth().clip(Shapes18).background(S1).border(1.dp, GlassEdge, Shapes18).tap(onClick = click).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(15.dp)).background(h.sev.col().copy(alpha = .14f)), Alignment.Center) { T(h.bed, h.sev.col(), 14, FontWeight.Bold, max = 1) }
            Column(Modifier.weight(1f)) { T(h.patient, Tx, 16, FontWeight.SemiBold, max = 1); T(statusLine(h), Mu, 12, max = 1) }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) { Chip(h.sev.title(), h.sev.col()); h.triage?.let { Chip("ESI $it", Pr) } }
        }
        T(h.sbar.s.ifBlank { "No situation yet" }, if (h.sbar.s.isBlank()) Mu else Tx, 14, max = 2)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SbarDots(h); T(wardName, Mu, 11, max = 1, mod = Modifier.weight(1f)); T("${h.openTasks} open", Mu, 12); T("${h.score}/8 · v${h.version}", Mu, 12)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun HomeScreen(vm: QipVm, open: (Handover) -> Unit, share: () -> Unit, onProfile: () -> Unit) {
    val day by vm.day.collectAsState()
    var addWard by remember { mutableStateOf(false) }
    var pickWard by remember { mutableStateOf(false) }
    if (addWard) AddWardSheet(vm) { addWard = false }
    if (pickWard) WardPickerSheet(vm, onDismiss = { pickWard = false }, onAdd = { pickWard = false; addWard = true })
    val w = vm.ward
    val wardDay = day.filter { it.ward == w?.id }
    val list = wardDay.filter { it.shift == vm.shift }.sortedWith(compareBy<Handover>({ it.bed.toIntOrNull() ?: Int.MAX_VALUE }, { it.bed }))
    Column(Modifier.fillMaxSize()) {
        HomeHeader(vm, list.size, list.count { it.sev != Sev.STABLE }, onProfile, { pickWard = true }, { w?.let { open(Handover(vm.date.toString(), vm.shift, it.id, "", "")) } }, share)
        DayStrip(vm)
        ShiftTabs(vm, Shift.values().associateWith { s -> wardDay.count { it.shift == s } })
        when {
            w == null -> Empty("Add your ward", "Start with ER or add your ward. Existing handovers are kept even if a ward is removed later.", "Add ward") { addWard = true }
            list.isEmpty() -> Empty("No handovers for ${vm.shift.label}", if (vm.date == Shifts.date()) "Tap ＋ Patient to start this shift's handover." else "Nothing was recorded for this shift on this day.")
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(24.dp, 4.dp, 24.dp, 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("${list.size}", "Patients", Tx, Modifier.weight(1f))
                        Stat("${list.count { it.sev != Sev.STABLE }}", "Need attention", CS, Modifier.weight(1f))
                        Stat("${list.sumOf { it.openTasks }}", "Open tasks", Pr, Modifier.weight(1f))
                    }
                }
                itemsIndexed(list, key = { _, h -> h.id }) { i, h -> PatientCard(h, vm.wardLabel(h.ward), Modifier.stagger(i)) { open(h) } }
            }
        }
    }
}
