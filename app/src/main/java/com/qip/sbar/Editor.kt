package com.qip.sbar

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable fun EditorScreen(vm: QipVm, start: Handover, back: () -> Unit, share: () -> Unit) {
    val ctx = LocalContext.current
    val saved by vm.all.collectAsState()
    var h by remember { mutableStateOf(start) }
    var originalId by remember { mutableStateOf(start.id) }
    var k by remember { mutableStateOf(0) }
    var nt by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val exists = saved.any { it.id == originalId }
    val clash = saved.any { it.id == h.id && h.id != originalId }
    val ward = vm.wards.firstOrNull { it.id == h.ward }
    val cols = listOf(CS, CB, CA, CR)
    val names = listOf("Situation", "Background", "Assessment", "Recommendation")
    val hints = listOf(
        "What is happening right now?", "Context that led here: history, meds, code status, lines.",
        "What do you think the problem is, and is it getting better or worse?", "What do you want done? Include an if-then for watch/unstable patients."
    )
    val quick = listOf(
        listOf("Reason: ", "Vitals: ", "Pain: ", "Event: "),
        listOf("PMH: ", "Allergies: ", "Code status: ", "Lines/tubes: ", "Key meds: "),
        listOf("Impression: ", "Trend: ", "Concern: "),
        listOf("If ", " then call ", "Review at ", "Monitor ", "Repeat ")
    )
    val templates = listOf(
        "S: 68M post-op day 1 after lap chole. New onset SOB, SpO2 90% on room air, RR 28, HR 110, temp 38.2C.",
        "B: PMH HTN/T2DM. NKDA. Full code. On cefazolin, enoxaparin. No prior respiratory issues. Post-op Hb 10.2.",
        "A: Likely atelectasis vs early chest infection. Deteriorating respiratory status over last 2 hours, now needs 2L O2.",
        "R: Chest X-ray ordered. If SpO2 < 92% on 2L or RR > 30, call doctor immediately. Repeat obs in 30 min and review within 1 hour."
    )
    val txt = listOf(h.sbar.s, h.sbar.b, h.sbar.a, h.sbar.r)[k]
    fun set(v: String) { h = h.copy(sbar = when (k) { 0 -> h.sbar.copy(s = v); 1 -> h.sbar.copy(b = v); 2 -> h.sbar.copy(a = v); else -> h.sbar.copy(r = v) }) }
    fun append(p: String) = set(txt + (if (p.startsWith(" ") || txt.isBlank() || txt.endsWith(" ") || txt.endsWith("\n")) "" else " ") + p)

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, title = { Text("Delete handover?") },
        text = { Text("Delete Bed ${h.bed.ifBlank { "?" }} (${h.patient.ifBlank { "unnamed" }}) for ${h.shift.label}. This removes it from this device.") },
        confirmButton = { TextButton({ vm.delete(h); if (start.id != h.id) vm.delete(start); confirmDelete = false; back() }) { Text("Delete", color = CS) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } }
    )

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(12.dp, 10.dp, 16.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph("‹") { back() }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                T(if (h.bed.isBlank()) "New patient" else "Bed ${h.bed}", Tx, 18, FontWeight.Bold)
                T("${ward?.name ?: "No ward"} · ${h.shift.label} · ${h.date}", Mu, 11, max = 1)
            }
            if (exists) Ghost("Delete", danger = true) { confirmDelete = true }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Picker("Ward", ward?.let { "${it.name} · ${it.type}" } ?: "Select ward", vm.wards.map { "${it.name} · ${it.type}" }) { o ->
                vm.wards.firstOrNull { "${it.name} · ${it.type}" == o }?.let { h = h.copy(ward = it.id); vm.selectWard(it) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Field(h.bed, { h = h.copy(bed = it.trim()) }, "Bed", Modifier.weight(1f))
                Field(h.patient, { h = h.copy(patient = it) }, "Patient", Modifier.weight(2f))
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Sev.values().forEach { s -> Pill(s.title(), h.sev == s, s.col(), Modifier.weight(1f)) { h = h.copy(sev = s) } } }
            if (ward?.type == "ER") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { (1..5).forEach { n -> Pill("ESI $n", h.triage == n, Pr, Modifier.weight(1f)) { h = h.copy(triage = n) } } }

            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                "SBAR".forEachIndexed { i, c ->
                    val s = listOf(sec(h.sbar.s), sec(h.sbar.b), sec(h.sbar.a), sec(h.sbar.r, true))[i]
                    val missing = (i == 0 && h.sbar.s.isBlank()) || (i == 3 && h.rNeedsIf() && !h.sbar.r.contains("if", true))
                    Column(
                        Modifier.weight(1f).clip(R14).background(if (i == k) cols[i] else S1).border(1.dp, if (i == k) cols[i] else Line, R14).clickable { k = i }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        T("$c", if (i == k) On else cols[i], 20, FontWeight.Bold)
                        T(if (missing) "needed" else if (s == 2) "✓" else if (s == 1) "·" else " ", if (i == k) On else if (missing) CS else Mu, 10, FontWeight.Bold)
                    }
                }
            }
            Column {
                T(names[k], cols[k], 18, FontWeight.Bold); T(hints[k], Mu, 12)
                Spacer(Modifier.height(8.dp))
                Field(txt, { set(it) }, names[k], Modifier.fillMaxWidth(), single = false, min = 6)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                    quick[k].forEach { q -> Box(Modifier.clip(RoundedCornerShape(10.dp)).background(S2).border(1.dp, Line, RoundedCornerShape(10.dp)).clickable { append(q) }.padding(10.dp, 6.dp)) { T(q.trim(), Mu, 12) } }
                }
                Spacer(Modifier.height(8.dp))
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("Example", Pr, 12, FontWeight.Bold, mod = Modifier.weight(1f))
                        TextButton({ if (txt.isBlank()) set(templates[k].substringAfter(": ").trim()) }) { Text("Use example") }
                    }
                    T(templates[k], Mu, 12)
                }
            }
            if (k == 3) Panel {
                Cap("Tasks / if-then actions"); Spacer(Modifier.height(4.dp))
                h.tasks.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(t.done, { h = h.copy(tasks = h.tasks.map { x -> if (x.id == t.id) x.copy(done = !x.done) else x }) }, colors = CheckboxDefaults.colors(checkedColor = CA, uncheckedColor = Mu, checkmarkColor = On))
                        T(t.text, if (t.done) Mu else Tx, 14, mod = Modifier.weight(1f))
                        Box(Modifier.clickable { h = h.copy(tasks = h.tasks.filter { it.id != t.id }) }.padding(8.dp)) { T("✕", Mu, 13) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(nt, { nt = it }, "Add task or if-then", Modifier.weight(1f))
                    TextButton({ if (nt.isNotBlank()) { h = h.copy(tasks = h.tasks + Task(text = nt.trim(), from = h.shift)); nt = "" } }) { Text("Add") }
                }
                if (h.bed.isNotBlank()) TextButton({
                    val c = vm.carryForward(h); val added = c.tasks.size - h.tasks.size; h = c
                    msg = if (added > 0) "Carried $added open task(s) from the previous handover" else "No unfinished tasks to carry forward"
                }) { Text("Carry forward unfinished tasks") }
            }
            LinearProgressIndicator({ h.score / 8f }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)), CA, S3)
            T("Completeness ${h.score}/8 · v${h.version} · ${h.status.name.lowercase()}", Mu, 12)
            if (h.givenBy != null) T("Given by ${h.givenBy}  ${h.givenAt?.let { fmt(it) } ?: ""}", Mu, 11)
            if (h.receivedBy != null) T("Received by ${h.receivedBy}${if (h.readBack) " (read-back ✓)" else ""}", Mu, 11)
            if (clash) T("Bed ${h.bed} already has a handover for this shift. Open it from the list instead.", CB, 12)
            if (msg.isNotBlank()) T(msg, if (msg.contains("required", true) || msg.contains("must", true)) CS else CA, 12)
            T("Communication aid only — not a medical record.", Mu, 11)
        }
        Row(Modifier.fillMaxWidth().background(S1).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Ghost("Save draft", Modifier.weight(1f)) {
                if (clash) msg = "That bed already exists for this shift"
                else if (vm.save(h, originalId)) { originalId = h.id; Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show(); back() }
                else msg = "Bed and a ward are required"
            }
            Btn("Give & share", Modifier.weight(1f), enabled = h.bed.isNotBlank() && h.patient.isNotBlank() && !clash) {
                val err = vm.give(h, originalId)
                if (err != null) { msg = err; if (err.contains("Situation")) k = 0; if (err.contains("Recommendation")) k = 3 }
                else { originalId = h.id; msg = ""; share() }
            }
        }
    }
}
