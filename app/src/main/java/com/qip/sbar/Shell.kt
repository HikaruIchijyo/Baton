package com.qip.sbar

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@Composable fun QipApp(vm: QipVm = viewModel()) {
    var tab by remember { mutableStateOf(Dest.HOME) }
    var edit by remember { mutableStateOf<Handover?>(null) }
    var share by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    val day by vm.day.collectAsState()
    val needProfile = vm.ready && vm.profile.name.isBlank()
    val openTasks = day.filter { it.ward == vm.ward?.id && it.shift == vm.shift }.sumOf { it.openTasks }

    BackHandler(share || edit != null || (showProfile && !needProfile) || tab == Dest.SETTINGS) {
        when {
            share -> share = false
            edit != null -> edit = null
            tab == Dest.SETTINGS -> tab = Dest.HOME
            else -> showProfile = false
        }
    }
    Box(Modifier.fillMaxSize().background(Bg).glowBackdrop(Pr, 1f)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            when {
                !vm.ready -> Box(Modifier.fillMaxSize(), Alignment.Center) { BatonLogo(84.dp) }
                vm.appLockEnabled && !vm.appUnlocked -> LockScreen(vm)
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
                                Dest.SETTINGS -> SettingsScreen(vm, { tab = Dest.HOME })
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

@Composable private fun LockScreen(vm: QipVm) {
    var pin by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        BatonLogo(72.dp)
        Spacer(Modifier.height(20.dp))
        T("Baton locked", Tx, 28, FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        T("Enter your local PIN to unlock this device's Baton data.", Mu, 14)
        Spacer(Modifier.height(18.dp))
        Field(pin, { pin = it.filter(Char::isDigit).take(8) }, "PIN", Modifier.fillMaxWidth())
        vm.appLockError?.let { Spacer(Modifier.height(8.dp)); T(it, CS, 13) }
        Spacer(Modifier.height(14.dp))
        Btn("Unlock", Modifier.fillMaxWidth(), enabled = pin.length >= 4) { vm.unlockApp(pin); if (!vm.appUnlocked) pin = "" }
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Add patient") { onNew() }; Ghost("Share") { onShare() } }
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
@Composable fun SettingsScreen(vm: QipVm, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(0) }
    val sections = listOf("Profile", "Wards", "Backup", "QIP cycle", "Templates", "App lock", "Sync", "About")
    val roles = listOf("Doctor", "Resident", "Intern", "Nurse", "Charge nurse", "Other")
    var name by remember(vm.profile.name) { mutableStateOf(vm.profile.name) }
    var role by remember(vm.profile.role) { mutableStateOf(if (vm.profile.role in roles) vm.profile.role else if (vm.profile.role.isBlank()) "Doctor" else "Other") }
    var customRole by remember(vm.profile.role) { mutableStateOf(if (vm.profile.role in roles || vm.profile.role.isBlank()) "" else vm.profile.role) }
    var shift by remember(vm.profile.shift) { mutableStateOf(vm.profile.shift) }
    var roleSheet by remember { mutableStateOf(false) }
    var addWard by remember { mutableStateOf(false) }
    var removeWard by remember { mutableStateOf<Ward?>(null) }
    var newWardName by remember { mutableStateOf("") }
    var newWardType by remember { mutableStateOf("ER") }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var restorePass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val cycles by vm.cycles.collectAsState()
    val templates by vm.templates.collectAsState()
    var cycleTitle by remember { mutableStateOf("") }
    var cycleStart by remember { mutableStateOf(vm.date.minusDays(29).toString()) }
    var cycleEnd by remember { mutableStateOf(vm.date.toString()) }
    var cyclePrepared by remember(vm.profile.name) { mutableStateOf(vm.profile.name) }
    var cycleMembers by remember { mutableStateOf("") }
    var cycleHead by remember { mutableStateOf("") }
    var cycleSupervisor by remember { mutableStateOf("") }
    var tplName by remember { mutableStateOf("") }
    var tplTasks by remember { mutableStateOf("") }
    var lanRunning by remember { mutableStateOf(false) }
    var lanInfo by remember { mutableStateOf("") }
    var lanHost by remember { mutableStateOf("") }
    var lanToken by remember { mutableStateOf("") }
    var lanBusy by remember { mutableStateOf(false) }
    var lanQr by remember { mutableStateOf("") }
    var scanLan by remember { mutableStateOf(false) }
    var adminPin by remember { mutableStateOf("") }
    var adminPin2 by remember { mutableStateOf("") }
    var adminUnlock by remember { mutableStateOf("") }
    val lanServer = remember { LanSyncServer(vm) }
    DisposableEffect(Unit) { onDispose { lanServer.stop() } }

    val createBackup = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val p = when {
                pass.length >= 6 && pass == pass2 -> pass.also { vm.setBackupPassword(it) }
                pass.isBlank() && pass2.isBlank() -> null
                else -> run { msg = "Password mismatch (min 6), or leave both blank."; return@rememberLauncherForActivityResult }
            }
            vm.setBackupLocation(uri, persist = true)
            busy = true
            scope.launch {
                msg = vm.backupNow(uri, p)
                if (msg == "Backup saved") { pass = ""; pass2 = "" }
                busy = false
            }
        }
    }
    val pickRestore = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
            confirmRestore = true
            msg = "Backup file selected. Enter password if the backup was password-protected, then preview/restore."
        }
    }
    val pickAuto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val p = when {
                pass.length >= 6 && pass == pass2 -> pass.also { vm.setBackupPassword(it) }
                pass.isBlank() && pass2.isBlank() -> null
                else -> run { msg = "Password mismatch (min 6), or leave both blank."; return@rememberLauncherForActivityResult }
            }
            vm.setBackupLocation(uri, persist = true)
            if (p == null && vm.backupHasPass) vm.clearBackupPassword() // explicit no-password selection
            vm.setAutoBackup(true)
            msg = if (vm.backupAuto) "Auto backup enabled" else (vm.backupError ?: "Could not enable auto backup")
        }
    }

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
    if (addWard) Sheet("Add ward", "Create a ward for handovers.", { addWard = false }) {
        Field(newWardName, { newWardName = it }, "Ward name (e.g. Emergency)", Modifier.fillMaxWidth())
        Cap("Type")
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { listOf("ER","IPD","ICU","OR","Other").forEach { t -> Pill(t, newWardType == t) { newWardType = t } } }
        Btn("Add ward", Modifier.fillMaxWidth(), enabled = newWardName.trim().isNotBlank()) { vm.addWard(newWardName, newWardType); newWardName = ""; newWardType = "ER"; addWard = false }
        Ghost("Cancel", Modifier.fillMaxWidth()) { addWard = false }
    }
    val delWard = removeWard
    if (delWard != null) Sheet("Remove ward?", "Remove \"${delWard.name}\" from the list. Existing handovers will NOT be deleted and will show as \"Unknown ward\".", { removeWard = null }) {
        T("This only removes the ward from the list.", Mu, 13)
        Btn("Remove ward", Modifier.fillMaxWidth()) { vm.deleteWard(delWard); removeWard = null }
        Ghost("Keep ward", Modifier.fillMaxWidth()) { removeWard = null }
    }
    if (confirmRestore && pendingRestoreUri != null) Sheet("Restore backup?", "This replaces current wards, profile, handovers, scores, tasks, cycles, templates and audit log on this device with the backup file contents.", { confirmRestore = false; pendingRestoreUri = null }) {
        T("Encrypted backup. Password is only needed if the backup was password-protected.", CS, 13)
        val uri = pendingRestoreUri
        Field(restorePass, { restorePass = it }, "Backup password (if set)", Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Ghost("Preview", Modifier.weight(1f)) {
                if (uri == null) { msg = "No backup file selected." }
                else {
                    busy = true
                    scope.launch {
                        msg = runCatching {
                            val p = vm.previewBackup(uri, restorePass.takeIf { it.isNotBlank() })
                            "Backup preview: ${p.createdAt}, v${p.appVersion}, ${p.encrypted}, ${p.wards} wards, ${p.handovers} handovers, ${p.logs} logs, ${p.cycles} cycles, ${p.templates} templates"
                        }.getOrElse { "Preview failed: ${it.message ?: "wrong password or corrupted backup"}" }
                        busy = false
                    }
                }
            }
            Btn(if (busy) "Restoring..." else "Restore", Modifier.weight(1f), enabled = !busy) {
                busy = true
                scope.launch {
                    msg = if (uri == null) "No file selected" else vm.restoreBackupFromUri(uri, restorePass.takeIf { it.isNotBlank() })
                    busy = false
                    if (!msg.startsWith("Restore failed") && !msg.startsWith("Invalid") && !msg.startsWith("Unsupported") && !msg.startsWith("Password required")) { restorePass = ""; confirmRestore = false; pendingRestoreUri = null }
                }
            }
        }
        Ghost("Cancel", Modifier.fillMaxWidth()) { confirmRestore = false; pendingRestoreUri = null }
    }

    Column(Modifier.fillMaxSize()) {
        Head("Baton · offline & on-device", "Settings") { Ghost("Back") { back() } }
        if (vm.adminLockEnabled && !vm.adminUnlocked) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel {
                    T("Admin settings locked", Tx, 18, FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    T("Enter the admin PIN to change settings on this device. Handover entry is not affected.", Mu, 13)
                    Spacer(Modifier.height(12.dp))
                    Field(adminUnlock, { adminUnlock = it.filter(Char::isDigit).take(8) }, "Admin PIN", Modifier.fillMaxWidth())
                    vm.adminLockError?.let { Spacer(Modifier.height(8.dp)); T(it, CS, 13) }
                    Spacer(Modifier.height(12.dp))
                    Btn("Unlock settings", Modifier.fillMaxWidth(), enabled = adminUnlock.length >= 4) {
                        val ok = vm.unlockAdmin(adminUnlock)
                        if (!ok) adminUnlock = ""
                    }
                }
            }
            return
        }
        Seg(sections, section) { section = it }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (msg.isNotBlank()) Panel { T(msg, if (msg.contains("failed", true) || msg.contains("denied", true) || msg.contains("Wrong", true) || msg.contains("mismatch", true) || msg.contains("required", true)) CS else CA, 12) }
            when (section) {
                0 -> {
                    Panel {
                        T("Profile & shift", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Used on handovers, acknowledgements and the audit log. Stored on this device only.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        Field(name, { name = it }, "Your name", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Cap("Role")
                        Row(Modifier.fillMaxWidth().clip(R14).background(S1).border(1.dp, Line, R14).tap { roleSheet = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(role, Tx, 15, mod = Modifier.weight(1f)); T("▾", Mu, 16)
                        }
                        if (role == "Other") { Spacer(Modifier.height(10.dp)); Field(customRole, { customRole = it }, "Specify role", Modifier.fillMaxWidth()) }
                        Spacer(Modifier.height(12.dp))
                        Cap("Default shift")
                        Shift.values().forEach { s ->
                            val sel = shift == s
                            Panel(click = { shift = s }, mod = Modifier.padding(top = 8.dp).border(1.dp, if (sel) Pr else Color(0x00000000), Shapes18)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { T("${s.label} · ${s.range}", if (sel) Pr else Tx, 15, FontWeight.Bold); T(if (s == vm.profile.shift) "Current default" else "Tap to select", Mu, 12) }
                                    if (sel) T("✓", Pr, 20, FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Btn("Save profile", Modifier.fillMaxWidth(), enabled = name.trim().isNotBlank()) {
                            val finalRole = if (role == "Other") customRole.trim().ifBlank { "Other" } else role
                            vm.updateProfile(Profile(name.trim(), finalRole, shift))
                            msg = "Profile saved"
                        }
                    }
                }
                1 -> {
                    Panel {
                        T("Wards", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        val curWardName = vm.ward?.name ?: "none"
                        T("Current ward: $curWardName. Removing a ward keeps handover history and shows it as \"Unknown ward\".", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        vm.wards.forEach { w ->
                            val sel = vm.ward?.id == w.id
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(R14).background(if (sel) Pr.copy(alpha=.10f) else S1).border(1.dp, if (sel) Pr else Line, R14).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).tap { vm.selectWard(w) }) { T(w.name, if (sel) Pr else Tx, 15, FontWeight.Bold); T(if (sel) "${w.type} · selected" else w.type, Mu, 12) }
                                Box(Modifier.clip(CircleShape).background(S2).tap { removeWard = w }.padding(10.dp, 6.dp)) { T("Remove", CS, 12, FontWeight.Bold) }
                            }
                        }
                        if (vm.wards.isEmpty()) T("No saved wards. Add ER or another ward.", Mu, 13)
                        Spacer(Modifier.height(10.dp))
                        Btn("Add ward", Modifier.fillMaxWidth()) { addWard = true }
                    }
                }
                2 -> {
                    Panel {
                        T("Encrypted file backup", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Backups are always encrypted (AES-GCM). Password is optional: with password = portable/stronger; without password = encrypted with a local device key (restore on this device).", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        Field(pass, { pass = it }, "Backup password (optional, min 6)", Modifier.fillMaxWidth())
                        Field(pass2, { pass2 = it }, "Confirm password (if used)", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        val passReady = (pass.isBlank() && pass2.isBlank()) || (pass.length >= 6 && pass == pass2)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn(if (busy) "Working..." else "Backup now", Modifier.weight(1f), enabled = !busy && passReady) {
                                val p = when {
                                    pass.length >= 6 && pass == pass2 -> pass.also { vm.setBackupPassword(it) }
                                    pass.isBlank() && pass2.isBlank() -> null
                                    else -> { msg = "Password mismatch (or use min 6 chars), or leave both blank."; return@Btn }
                                }
                                val existing = vm.backupUri?.let { android.net.Uri.parse(it) }
                                val canUseExisting = existing != null && vm.backupLocationAccessible()
                                if (canUseExisting) {
                                    busy = true
                                    scope.launch { msg = vm.backupNow(existing, p); busy = false }
                                } else {
                                    if (existing != null && !canUseExisting) msg = "Backup file permission lost. Reselect file."
                                    val name = "baton-backup-${java.time.LocalDate.now()}.batonbak"
                                    createBackup.launch(name)
                                }
                            }
                            Ghost("Restore from file", Modifier.weight(1f)) { if (!busy) pickRestore.launch(arrayOf("*/*")) }
                        }
                        T(if (vm.backupHasPass) "Password-protected backup mode is saved on this device (optional)." else "No password saved. Manual/auto backups can still run encrypted with a local device key.", Mu, 11)
                        Spacer(Modifier.height(12.dp))
                        Divider(color = Line); Spacer(Modifier.height(12.dp))
                        T("Auto backup (daily + after changes)", Tx, 15, FontWeight.Bold)
                        T("When enabled, Baton saves an encrypted backup to the selected file after changes (debounced) and also checks daily when opened.", Mu, 12)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T(if (vm.backupAuto) "Auto backup is ON" else "Auto backup is OFF", if (vm.backupAuto) CA else Mu, 13, FontWeight.Bold)
                                val label = vm.backupUri?.let { vm.backupLocationLabel() } ?: "No backup file selected"
                                val ok = vm.backupUri == null || vm.backupLocationAccessible()
                                T(label + if (!ok) " · permission lost, reselect file" else "", if (ok) Mu else CS, 11)
                            }
                            Switch(vm.backupAuto, {
                                if (it) {
                                    when {
                                        pass.length >= 6 && pass == pass2 -> { vm.setBackupPassword(pass); if (vm.backupUri != null) { vm.setAutoBackup(true); msg = "Auto backup enabled" } else pickAuto.launch("baton-auto-backup.batonbak") }
                                        pass.isBlank() && pass2.isBlank() && vm.backupUri != null -> { vm.setAutoBackup(true); msg = "Auto backup enabled" }
                                        pass.isBlank() && pass2.isBlank() && vm.backupUri == null -> { pickAuto.launch("baton-auto-backup.batonbak") }
                                        else -> msg = "Password mismatch (min 6), or leave both blank."
                                    }
                                } else { vm.setAutoBackup(false); msg = "Auto backup off" }
                            })
                        }
                        if (vm.backupUri != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Ghost("Change file", Modifier.weight(1f)) {
                                when {
                                    pass.length >= 6 && pass == pass2 -> { vm.setBackupPassword(pass); pickAuto.launch("baton-auto-backup.batonbak") }
                                    pass.isBlank() && pass2.isBlank() -> pickAuto.launch("baton-auto-backup.batonbak")
                                    else -> msg = "Password mismatch (min 6), or leave both blank."
                                }
                            }
                                Ghost("Remove file", Modifier.weight(1f), danger = true) { vm.clearBackupLocation(); msg = "Backup file removed" }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        T("Last backup: ${if (vm.backupLast > 0L) fmtFull(vm.backupLast) else "never"}", Mu, 12)
                        T("Mode: ${if (vm.backupHasPass) "password-protected encryption" else "local-device encryption (no password)"}", Mu, 11)
                        vm.backupError?.let { T(it, CS, 12) }
                        if (vm.backupHasPass) { Spacer(Modifier.height(8.dp)); Ghost("Forget saved password", danger = true) { vm.clearBackupPassword(); msg = "Saved backup password removed (backups will use local-device encryption unless password set again)" } }
                    }
                }
                3 -> {
                    Panel {
                        T("QIP cycle", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Define a period (e.g. 1 month) and team details for the QIP report.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        Field(cycleTitle, { cycleTitle = it }, "Cycle title (e.g. Jan SBAR audit)", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(cycleStart, { cycleStart = it }, "Start YYYY-MM-DD", Modifier.weight(1f))
                            Field(cycleEnd, { cycleEnd = it }, "End YYYY-MM-DD", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Field(cyclePrepared, { cyclePrepared = it }, "Prepared by", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Field(cycleMembers, { cycleMembers = it }, "Participating members (comma separated)", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Field(cycleHead, { cycleHead = it }, "Head / In-charge", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Field(cycleSupervisor, { cycleSupervisor = it }, "Under supervision of", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Btn("Save cycle", Modifier.fillMaxWidth(), enabled = cycleTitle.isNotBlank()) {
                            vm.saveCycle(QipCycle(title = cycleTitle.trim(), wardId = vm.ward?.id ?: "", startDate = cycleStart.trim(), endDate = cycleEnd.trim(), preparedBy = cyclePrepared.trim(), participants = cycleMembers.trim(), head = cycleHead.trim(), supervisor = cycleSupervisor.trim(), status = "active"))
                            msg = "QIP cycle saved"
                            cycleTitle = ""; cycleMembers = ""; cycleHead = ""; cycleSupervisor = ""
                        }
                    }
                    cycles.forEach { c ->
                        Panel {
                            T(c.title, Tx, 15, FontWeight.Bold)
                            T("${c.startDate} to ${c.endDate} · ${if (c.wardId.isBlank()) "All wards" else vm.wardLabel(c.wardId)} · ${c.status}", Mu, 12)
                            T("Prepared by ${c.preparedBy.ifBlank { "-" }} · Members: ${c.participants.ifBlank { "-" }}", Mu, 11)
                            val p = vm.cycleProgress(c)
                            T("Progress: ${p["items"]} handovers over ${p["days"]} day(s) · avg ${"%.1f".format((p["avg"] as? Float) ?: 0f)}/8 · ack ${(p["ack"] as? Int) ?: 0}% · read-back ${(p["readback"] as? Int) ?: 0}%", CA, 11)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton({ vm.saveCycle(c.copy(status = if (c.status == "active") "completed" else "active")) }) { Text(if (c.status == "active") "Mark completed" else "Reopen") }
                                TextButton({ vm.deleteCycle(c.id) }) { Text("Delete", color = CS) }
                            }
                        }
                    }
                }
                4 -> {
                    Panel {
                        T("Checklist templates", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Per-ward/role handoff task templates. Apply them from the editor.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        Field(tplName, { tplName = it }, "Template name", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Field(tplTasks, { tplTasks = it }, "Tasks (one per line)", Modifier.fillMaxWidth(), single = false, min = 3)
                        Spacer(Modifier.height(10.dp))
                        Btn("Save template", Modifier.fillMaxWidth(), enabled = tplName.isNotBlank() && tplTasks.isNotBlank()) {
                            val tasks = tplTasks.lines().map { it.trim() }.filter { it.isNotBlank() }
                            vm.saveTemplate(ChecklistTemplate(name = tplName.trim(), wardId = vm.ward?.id ?: "", role = vm.profile.role, tasks = tasks))
                            msg = "Template saved"; tplName = ""; tplTasks = ""
                        }
                    }
                    templates.forEach { t ->
                        Panel {
                            T(t.name, Tx, 15, FontWeight.Bold)
                            T("${if (t.wardId.isBlank()) "All wards" else vm.wardLabel(t.wardId)} · ${t.role.ifBlank { "Any role" }} · ${t.tasks.size} task(s)", Mu, 12)
                            t.tasks.take(4).forEach { task -> T("• $task", Mu, 11) }
                            TextButton({ vm.deleteTemplate(t.id) }) { Text("Delete", color = CS) }
                        }
                    }
                }
                5 -> {
                    var pin by remember { mutableStateOf("") }
                    var pin2 by remember { mutableStateOf("") }
                    Panel {
                        T("App lock (optional)", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Locks Baton on this device with a local PIN. No biometrics/password recovery; keep the PIN safe.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        T(if (vm.appLockEnabled) "App lock is ON" else "App lock is OFF", if (vm.appLockEnabled) CA else Mu, 13, FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Field(pin, { pin = it.filter(Char::isDigit).take(8) }, "New PIN (4-8 digits)", Modifier.fillMaxWidth())
                        Field(pin2, { pin2 = it.filter(Char::isDigit).take(8) }, "Confirm PIN", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn("Enable / change PIN", Modifier.weight(1f), enabled = pin.length >= 4 && pin == pin2) {
                                msg = vm.setAppLockPin(pin); pin = ""; pin2 = ""
                            }
                            Ghost("Disable", Modifier.weight(1f), danger = true, enabled = vm.appLockEnabled) { vm.disableAppLock(); msg = "App lock disabled" }
                        }
                        if (vm.appLockEnabled) { Spacer(Modifier.height(8.dp)); Ghost("Lock now", Modifier.fillMaxWidth()) { vm.lockNow() } }
                    }
                    Panel {
                        T("Admin settings PIN (optional)", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Controls who can change settings on this device. Role name is only a label; this PIN enforces settings access. No recovery if forgotten.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        T(if (vm.adminLockEnabled) "Admin settings lock is ON" else "Admin settings lock is OFF", if (vm.adminLockEnabled) CA else Mu, 13, FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Field(adminPin, { adminPin = it.filter(Char::isDigit).take(8) }, "New admin PIN (4-8 digits)", Modifier.fillMaxWidth())
                        Field(adminPin2, { adminPin2 = it.filter(Char::isDigit).take(8) }, "Confirm admin PIN", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn("Enable / change", Modifier.weight(1f), enabled = adminPin.length >= 4 && adminPin == adminPin2) {
                                msg = vm.setAdminPin(adminPin); adminPin = ""; adminPin2 = ""
                            }
                            Ghost("Disable", Modifier.weight(1f), danger = true, enabled = vm.adminLockEnabled) { vm.disableAdminPin(); msg = "Admin settings PIN disabled" }
                        }
                        if (vm.adminLockEnabled) { Spacer(Modifier.height(8.dp)); Ghost("Lock settings now", Modifier.fillMaxWidth()) { vm.lockAdmin(); adminUnlock = "" } }
                    }
                }
                6 -> {
                    Panel {
                        T("Device sync (local)", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Sync over same Wi‑Fi/LAN. Start server and let the other device scan the QR (or use manual URL/token). Encrypted payload, preview before apply. Never syncs app lock/PIN, backup secrets, or backup file location.", Mu, 12)
                        Spacer(Modifier.height(10.dp))
                        T(if (lanRunning) "LAN sync server: ON" else "LAN sync server: OFF", if (lanRunning) CA else Mu, 13, FontWeight.Bold)
                        if (lanInfo.isNotBlank()) { Spacer(Modifier.height(6.dp)); T(lanInfo, Mu, 12) }
                        if (lanRunning && lanQr.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            T("Scan this QR on the other device", Tx, 13, FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Qr(lanQr, Modifier.size(220.dp)) }
                            Spacer(Modifier.height(6.dp))
                            T("QR contains connection info only (URL + token), not your data.", Mu, 11)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn(if (lanRunning) "Stop server" else "Start server", Modifier.weight(1f)) {
                                if (lanRunning) { lanServer.stop(); lanRunning = false; lanInfo = "Server stopped"; lanQr = "" }
                                else {
                                    lanServer.start(); lanRunning = lanServer.running
                                    val ip = localIpAddress(ctx)
                                    val url = "http://$ip:${lanServer.actualPort}"
                                    lanQr = if (lanRunning) buildLanConnectPayload(url, lanServer.token, vm.meLabel) else ""
                                    lanInfo = if (lanRunning) "Share/scan on same Wi‑Fi:\n$url\nToken: ${lanServer.token}\n(Keep this screen open while syncing)" else (lanServer.lastError ?: "Could not start server")
                                }
                            }
                            Ghost("Copy info", Modifier.weight(1f), enabled = lanInfo.isNotBlank()) { copyText(ctx, "baton-sync", lanInfo); msg = "Sync info copied" }
                        }
                    }
                    Panel {
                        T("Connect by QR / pull-push", Tx, 15, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Scan the other device's server QR to fill connection details automatically, or enter URL/token manually. Preview before apply.", Mu, 12)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Ghost(if (scanLan) "Stop scan" else "Scan server QR", Modifier.weight(1f)) { scanLan = !scanLan }
                            Ghost("Clear", Modifier.weight(1f)) { lanHost = ""; lanToken = ""; msg = "Connection cleared" }
                        }
                        if (scanLan) {
                            Spacer(Modifier.height(10.dp))
                            QrScanner(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp))) { value ->
                                val parsed = parseLanConnectPayload(value)
                                if (parsed != null) {
                                    lanHost = parsed.first; lanToken = parsed.second; scanLan = false
                                    msg = "Server QR scanned${if (parsed.third.isNotBlank()) " (${parsed.third})" else ""}. You can Preview pull now."
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            T("Point camera at the server QR shown on the other device.", Mu, 11)
                        }
                        Spacer(Modifier.height(8.dp))
                        Field(lanHost, { lanHost = it }, "Server URL (e.g. http://192.168.1.5:45678)", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Field(lanToken, { lanToken = it }, "Token", Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Ghost(if (lanBusy) "Working..." else "Preview pull", Modifier.weight(1f), enabled = !lanBusy && lanHost.isNotBlank() && lanToken.isNotBlank()) {
                                lanBusy = true
                                scope.launch {
                                    msg = runCatching {
                                        val raw = LanSyncClient.pull(lanHost, lanToken)
                                        val preview = vm.previewSyncPayload(raw)
                                        "Pull preview from ${preview.deviceName.ifBlank { "device" }}: ${preview.report.summary()} (total ${preview.report.total()}). Use Apply pull to merge."
                                    }.getOrElse { "Preview failed: ${it.message}" }
                                    lanBusy = false
                                }
                            }
                            Btn(if (lanBusy) "Working..." else "Apply pull", Modifier.weight(1f), enabled = !lanBusy && lanHost.isNotBlank() && lanToken.isNotBlank()) {
                                lanBusy = true
                                scope.launch {
                                    msg = runCatching {
                                        val raw = LanSyncClient.pull(lanHost, lanToken)
                                        val preview = vm.previewSyncPayload(raw)
                                        val report = vm.applySyncPayload(raw)
                                        "Pulled from ${preview.deviceName.ifBlank { "device" }}: $report"
                                    }.getOrElse { "Pull failed: ${it.message}" }
                                    lanBusy = false
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Ghost(if (lanBusy) "Working..." else "Push to device", Modifier.weight(1f), enabled = !lanBusy && lanHost.isNotBlank() && lanToken.isNotBlank()) {
                                lanBusy = true
                                scope.launch {
                                    msg = runCatching {
                                        val payload = vm.buildSyncPayload(includeProfile = false, includeLogs = true)
                                        val resp = LanSyncClient.push(lanHost, lanToken, payload)
                                        "Push sent. Receiver must review/apply it in Inbox. Response: $resp"
                                    }.getOrElse { "Push failed: ${it.message}" }
                                    lanBusy = false
                                }
                            }
                        }
                    }
                }
                else -> {
                    Panel {
                        T("About", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Baton (QIP / SBAR). Offline, on-device. Communication/QIP aid, not a medical record.", Mu, 13)
                        Spacer(Modifier.height(8.dp))
                        val ver = ctx.packageManager.runCatching { getPackageInfo(ctx.packageName, 0).versionName ?: "0.4.0" }.getOrDefault("0.4.0")
                        T("Version: $ver", Mu, 12)
                    }
                    Panel {
                        T("Data & exports", Tx, 16, FontWeight.Bold); Spacer(Modifier.height(6.dp))
                        T("Reports and audit logs can be exported from the Report tab. Encrypted backups include wards, profile, handovers, scores, tasks, cycles, templates and audit log. Sync is available via QR/Nearby/Inbox and Settings > Sync.", Mu, 12)
                    }
                }
            }
            if (msg.isNotBlank()) T(msg, if (msg.contains("failed", true) || msg.contains("wrong", true) || msg.contains("Invalid", true) || msg.contains("Could not", true)) CS else CA, 12)
            T("Tip: you can also edit your profile from the Home avatar.", Mu, 11)
        }
    }
}

@Composable fun HomeScreen(vm: QipVm, open: (Handover) -> Unit, share: () -> Unit, onProfile: () -> Unit) {
    val day by vm.day.collectAsState()
    var addWard by remember { mutableStateOf(false) }
    var pickWard by remember { mutableStateOf(false) }
    if (addWard) AddWardSheet(vm) { addWard = false }
    if (pickWard) WardPickerSheet(vm, onDismiss = { pickWard = false }, onAdd = { pickWard = false; addWard = true })
    val w = vm.ward
    val wardDay = day.filter { it.ward == w?.id && !it.archived }
    val list = wardDay.filter { it.shift == vm.shift }.sortedWith(compareBy<Handover>({ when(it.effectiveAcuity){Acuity.CRITICAL->0; Acuity.WATCH->1; Acuity.STABLE->2} }, { it.bed.toIntOrNull() ?: Int.MAX_VALUE }, { it.bed }))
    Column(Modifier.fillMaxSize()) {
        HomeHeader(vm, list.size, list.count { it.sev != Sev.STABLE }, onProfile, { pickWard = true }, { w?.let { open(Handover(vm.date.toString(), vm.shift, it.id, "", "")) } }, share)
        DayStrip(vm)
        ShiftTabs(vm, Shift.values().associateWith { s -> wardDay.count { it.shift == s } })
        when {
            w == null -> Empty("Add your ward", "Start with ER or add your ward. Existing handovers are kept even if a ward is removed later.", "Add ward") { addWard = true }
            list.isEmpty() -> Empty("No handovers for ${vm.shift.label}", if (vm.date == Shifts.date()) "Tap Add patient to start this shift's handover." else "Nothing was recorded for this shift on this day.")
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
