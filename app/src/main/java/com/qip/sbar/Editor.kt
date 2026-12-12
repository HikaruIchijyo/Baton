package com.qip.sbar

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

private data class SField(val key: String, val label: String, val hint: String, val def: String, val min: Int = 1)

private fun sFields(k: Int): List<SField> = when (k) {
    0 -> listOf(
        SField("reason", "Reason", "Reason for handover / admission", "No acute issue reported"),
        SField("vitals", "Vitals", "HR, BP, RR, SpO2, Temp", "Stable / not specified"),
        SField("pain", "Pain", "Pain score / location", "Not reported"),
        SField("event", "Event / concern", "What changed or happened", "No new events reported"),
        SField("other", "Other notes", "Anything else important", "", 2)
    )
    1 -> listOf(
        SField("pmh", "PMH", "Relevant history", "Not specified"),
        SField("allergies", "Allergies", "Drug/other allergies", "Not reported"),
        SField("code", "Code status", "Full code / DNR etc.", "Not confirmed"),
        SField("lines", "Lines / tubes", "IV, catheter, drains", "None reported"),
        SField("meds", "Key meds", "Important medications", "Not specified"),
        SField("other", "Other notes", "Anything else relevant", "", 2)
    )
    2 -> listOf(
        SField("impression", "Impression", "What you think is going on", "Stable, no acute concern stated"),
        SField("trend", "Trend", "Improving / same / worsening", "No change reported"),
        SField("concern", "Concern", "What you are worried about", "No immediate concern reported"),
        SField("other", "Other notes", "Anything else important", "", 2)
    )
    else -> listOf(
        SField("if", "If", "Trigger / condition", "condition worsens"),
        SField("then", "Then call", "Who to call / action", "responsible clinician per local protocol"),
        SField("review", "Review at", "When to review", "As clinically indicated"),
        SField("monitor", "Monitor", "What to monitor", "Routine observations as per plan"),
        SField("other", "Other actions", "Other tasks / plans", "", 2)
    )
}

private fun parseSection(k: Int, text: String): MutableMap<String, String> {
    val out = linkedMapOf<String, String>()
    val fields = sFields(k)
    fields.forEach { out[it.key] = "" }
    if (text.isBlank()) return out
    val known = fields.associateBy { it.label.lowercase() }
    val aliases = mapOf("s" to when(k){0->"reason" else->null}, "b" to when(k){1->"other" else->null}, "a" to when(k){2->"impression" else->null}, "r" to when(k){3->"other" else->null})
    val other = mutableListOf<String>()
    for (raw in text.lines()) {
        val line = raw.trim()
        if (line.isBlank()) continue
        val idx = line.indexOf(':')
        val key = if (idx > 0) {
            val label = line.substring(0, idx).trim().lowercase()
            known[label]?.key ?: aliases[label]
        } else null
        if (key != null) {
            val value = line.substring(idx + 1).trim()
            out[key] = listOf(out[key].orEmpty(), value).filter { it.isNotBlank() }.joinToString(" ")
        } else {
            other.add(line)
        }
    }
    if (out.values.all { it.isBlank() } && text.isNotBlank()) {
        val target = when (k) { 0 -> "reason"; 1 -> "other"; 2 -> "impression"; else -> "other" }
        out[target] = text.trim()
    } else if (other.isNotEmpty()) {
        out["other"] = listOf(out["other"].orEmpty(), other.joinToString(" ")).filter { it.isNotBlank() }.joinToString(" ")
    }
    return out
}

private fun composeSection(k: Int, values: Map<String, String>, useDefaults: Boolean): String {
    val fields = sFields(k)
    return buildString {
        for (f in fields) {
            val raw = values[f.key].orEmpty().trim()
            val v = when {
                raw.isNotBlank() -> raw
                useDefaults && f.def.isNotBlank() -> f.def
                else -> ""
            }
            if (v.isNotBlank()) appendLine("${f.label}: $v")
        }
    }.trim()
}

private fun normalizeSbarForSave(s: Sbar): Sbar {
    fun norm(k: Int, t: String): String {
        val v = parseSection(k, t)
        return composeSection(k, v, useDefaults = true)
    }
    return Sbar(norm(0, s.s), norm(1, s.b), norm(2, s.a), norm(3, s.r))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun WardPickerField(label: String, value: String, wards: List<Ward>, selectedId: String, onSelect: (Ward) -> Unit, onAdd: (String, String) -> Unit, onDelete: (Ward) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Ward?>(null) }
    Column {
        Cap(label); Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().clip(R14).background(S1).border(1.dp, Line, R14).tap { open = true }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            T(value, Tx, 14, mod = Modifier.weight(1f)); T("▾", Mu, 14)
        }
    }
    val del = confirmDelete
    if (del != null) Sheet("Remove ward?", "Remove \"${del.name}\" from the list. Existing handovers will NOT be deleted and will show as \"Unknown ward\".", { confirmDelete = null }) {
        T("This only removes the ward from the list. Handovers keep their data.", Mu, 13)
        Btn("Remove ward", Modifier.fillMaxWidth()) { onDelete(del); confirmDelete = null }
        Ghost("Keep ward", Modifier.fillMaxWidth()) { confirmDelete = null }
    } else if (add) {
        var name by remember { mutableStateOf("") }; var type by remember { mutableStateOf("ER") }
        Sheet("Add ward", "Create a ward. You can remove it later.", { add = false }) {
            Field(name, { name = it }, "Ward name", Modifier.fillMaxWidth())
            Cap("Type")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { listOf("ER","IPD","ICU","OR","Other").forEach { t -> Pill(t, type == t) { type = t } } }
            Btn("Add ward", Modifier.fillMaxWidth(), enabled = name.trim().isNotBlank()) { onAdd(name, type); add = false }
            Ghost("Cancel", Modifier.fillMaxWidth()) { add = false }
        }
    } else if (open) Sheet("Select ward", "Choose a ward. Removed wards stay in history as \"Unknown ward\".", { open = false }) {
        wards.forEach { w ->
            val sel = w.id == selectedId
            Row(Modifier.fillMaxWidth().clip(R14).background(if (sel) Pr.copy(alpha=.12f) else S1).border(1.dp, if (sel) Pr else Line, R14).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).tap { onSelect(w); open = false }) { T(w.name, if (sel) Pr else Tx, 15, FontWeight.Bold); T(w.type, Mu, 12) }
                Box(Modifier.clip(CircleShape).background(S2).tap { confirmDelete = w }.padding(10.dp, 6.dp)) { T("Remove", CS, 12, FontWeight.Bold) }
            }
        }
        if (wards.isEmpty()) T("No saved wards. Add ER or another ward.", Mu, 13)
        Btn("Add ward", Modifier.fillMaxWidth()) { open = false; add = true }
    }
}

@Composable fun EditorScreen(vm: QipVm, start: Handover, back: () -> Unit, share: () -> Unit) {
    val ctx = LocalContext.current
    val saved by vm.all.collectAsState()
    var h by remember { mutableStateOf(start) }
    var originalId by remember { mutableStateOf(start.id) }
    var k by remember { mutableStateOf(0) }
    var nt by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var fullText by remember { mutableStateOf(false) }
    var lastK by remember { mutableStateOf(k) }
    val fieldState = remember(start.id) {
        mutableStateMapOf<String, String>().apply {
            for (i in 0..3) parseSection(i, when (i) { 0 -> start.sbar.s; 1 -> start.sbar.b; 2 -> start.sbar.a; else -> start.sbar.r }).forEach { (kk, vv) -> put("$i|$kk", vv) }
        }
    }
    if (lastK != k) {
        // leaving a section: if full-text was used, parse it into boxes so state stays in sync
        if (fullText) {
            val txt = listOf(h.sbar.s, h.sbar.b, h.sbar.a, h.sbar.r)[lastK]
            parseSection(lastK, txt).forEach { (kk, vv) -> fieldState["$lastK|$kk"] = vv }
        }
        fullText = false
        lastK = k
    }
    val exists = saved.any { it.id == originalId }
    val clash = saved.any { it.id == h.id && h.id != originalId }
    val sameBed = saved.firstOrNull { it.id != originalId && it.ward == h.ward && it.date == h.date && it.shift == h.shift && it.bed.equals(h.bed, true) && !it.archived }
    val ward = vm.wards.firstOrNull { it.id == h.ward }
    val cols = listOf(CS, CB, CA, CR)
    val names = listOf("Situation", "Background", "Assessment", "Recommendation")
    val carryCandidates = remember(h.ward, h.bed, h.date, h.shift, saved.size) { vm.carryForwardCandidates(h).filter { it.bed.equals(h.bed, true) || h.bed.isBlank() }.take(8) }
    val hints = listOf(
        "What is happening right now?", "Context that led here: history, meds, code status, lines.",
        "What do you think the problem is, and is it getting better or worse?", "What do you want done? Include an if-then for watch/unstable patients."
    )
    val templates = listOf(
        "Reason: Post-op day 1 after lap chole\nVitals: SpO2 90% on room air, RR 28, HR 110, Temp 38.2C\nPain: Not reported\nEvent / concern: New onset SOB",
        "PMH: HTN/T2DM\nAllergies: NKDA\nCode status: Full code\nLines / tubes: None reported\nKey meds: Cefazolin, enoxaparin\nOther notes: Post-op Hb 10.2, no prior respiratory issues",
        "Impression: Likely atelectasis vs early chest infection\nTrend: Deteriorating over last 2 hours\nConcern: Now needs 2L O2 to maintain saturations",
        "If: SpO2 < 92% on 2L or RR > 30\nThen call: Doctor immediately\nReview at: Within 1 hour\nMonitor: Repeat obs in 30 min\nOther actions: Chest X-ray ordered"
    )
    fun syncFromBoxes() {
        h = h.copy(sbar = Sbar(
            composeSection(0, sFields(0).associate { it.key to (fieldState["0|${it.key}"] ?: "") }, false),
            composeSection(1, sFields(1).associate { it.key to (fieldState["1|${it.key}"] ?: "") }, false),
            composeSection(2, sFields(2).associate { it.key to (fieldState["2|${it.key}"] ?: "") }, false),
            composeSection(3, sFields(3).associate { it.key to (fieldState["3|${it.key}"] ?: "") }, false)
        ))
    }
    fun setRaw(v: String) { h = h.copy(sbar = when (k) { 0 -> h.sbar.copy(s = v); 1 -> h.sbar.copy(b = v); 2 -> h.sbar.copy(a = v); else -> h.sbar.copy(r = v) }) }
    fun loadBoxesFromText() {
        val txt = listOf(h.sbar.s, h.sbar.b, h.sbar.a, h.sbar.r)[k]
        parseSection(k, txt).forEach { (kk, vv) -> fieldState["$k|$kk"] = vv }
    }
    fun normalized(): Handover {
        // apply defaults for any empty box into the handover text
        val sb = Sbar(
            composeSection(0, sFields(0).associate { it.key to (fieldState["0|${it.key}"] ?: "") }, true),
            composeSection(1, sFields(1).associate { it.key to (fieldState["1|${it.key}"] ?: "") }, true),
            composeSection(2, sFields(2).associate { it.key to (fieldState["2|${it.key}"] ?: "") }, true),
            composeSection(3, sFields(3).associate { it.key to (fieldState["3|${it.key}"] ?: "") }, true)
        )
        return h.copy(sbar = sb)
    }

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
            val wardLabel = ward?.let { "${it.name} · ${it.type}" } ?: vm.wardLabel(h.ward).let { if (it == "Unknown ward") "Unknown ward (select a ward)" else it }
            WardPickerField(label = "Ward", value = wardLabel, wards = vm.wards, selectedId = h.ward, onSelect = { w -> h = h.copy(ward = w.id); vm.selectWard(w) }, onAdd = { n,t -> vm.addWard(n,t)?.let { h = h.copy(ward = it.id) } }, onDelete = { w -> vm.deleteWard(w) })
            if (h.ward.isNotBlank() && vm.wards.none { it.id == h.ward }) T("This handover's saved ward was removed. It will be kept as \"Unknown ward\" until you select a ward.", CB, 12)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Field(h.bed, { h = h.copy(bed = it.trim()) }, "Bed", Modifier.weight(1f))
                Field(h.patient, { h = h.copy(patient = it) }, "Patient", Modifier.weight(2f))
            }
            if (sameBed != null) T("Duplicate bed warning: Bed ${sameBed.bed} already exists for ${sameBed.shift.label} ${sameBed.date} in this ward (${sameBed.patient.ifBlank { "unnamed" }}).", CB, 12)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Sev.values().forEach { s -> Pill(s.title(), h.sev == s, s.col(), Modifier.weight(1f)) { h = h.copy(sev = s) } } }
            Cap("Acuity / status")
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                listOf(null to "Auto", Acuity.STABLE to "Stable", Acuity.WATCH to "Watch", Acuity.CRITICAL to "Critical").forEach { (a, label) ->
                    val sel = h.acuity == a
                    Pill(label, sel, when(a){Acuity.CRITICAL->CS; Acuity.WATCH->CB; Acuity.STABLE->CA; null->Pr}, Modifier.weight(1f)) { h = h.copy(acuity = a) }
                }
            }
            if (ward?.type == "ER") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { (1..5).forEach { n -> Pill("ESI $n", h.triage == n, Pr, Modifier.weight(1f)) { h = h.copy(triage = n) } } }
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T("Discharge / archive", Tx, 15, FontWeight.Bold); T("Archived handovers stay in history/export/backup but are hidden from active list.", Mu, 12) }
                    Switch(h.archived, { checked -> h = h.copy(archived = checked, archivedAt = if (checked) System.currentTimeMillis() else null) })
                }
            }

            // ---- Clinical scores (outside SBAR) ----
            Panel {
                Cap("Clinical scores"); Spacer(Modifier.height(4.dp))
                T("Add scores like NEWS2, MEWS, GCS, Pain or custom. Optional; included in share/export.", Mu, 12)
                Spacer(Modifier.height(8.dp))
                if (h.scores.isEmpty()) T("No scores added yet.", Mu, 12)
                h.scores.forEach { sc ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T("${sc.label}: ${sc.value}", Tx, 14, FontWeight.Bold)
                            if (sc.detail.isNotBlank()) T(sc.detail, Mu, 11)
                            T(sc.type, Mu, 10)
                        }
                        Box(Modifier.clickable { vm.removeScore(h, sc.id); h = h.copy(scores = h.scores.filter { it.id != sc.id }) }.padding(8.dp)) { T("✕", Mu, 13) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                var showAddScore by remember { mutableStateOf(false) }
                Ghost("＋ Add score", Modifier.fillMaxWidth()) { showAddScore = true }
                if (showAddScore) {
                    var presetIdx by remember { mutableStateOf(0) }
                    var valTxt by remember { mutableStateOf("") }
                    var detailTxt by remember { mutableStateOf("") }
                    var customLabel by remember { mutableStateOf("") }
                    Sheet("Add clinical score", "Record a score (not part of SBAR text).", { showAddScore = false }) {
                        val presets = ScoreCatalog.presets
                        Cap("Type"); Spacer(Modifier.height(6.dp))
                        presets.forEachIndexed { i, p ->
                            Panel(click = { presetIdx = i }) { T(if (presetIdx == i) "✓ ${p.label}" else p.label, if (presetIdx == i) Pr else Tx, 14, FontWeight.Bold) }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (presets[presetIdx].type == "CUSTOM") {
                            Field(customLabel, { customLabel = it }, "Score name", Modifier.fillMaxWidth())
                        }
                        Field(valTxt, { valTxt = it }, presets[presetIdx].hint.ifBlank { "Value" }, Modifier.fillMaxWidth())
                        Field(detailTxt, { detailTxt = it }, "Detail (optional)", Modifier.fillMaxWidth(), single = false, min = 2)
                        Btn("Add", Modifier.fillMaxWidth(), enabled = valTxt.trim().isNotBlank() && (presets[presetIdx].type != "CUSTOM" || customLabel.trim().isNotBlank())) {
                            val p = presets[presetIdx]
                            val lab = if (p.type == "CUSTOM") customLabel.trim() else p.label
                            val ent = ScoreEntry(type = p.type, label = lab, value = valTxt.trim(), detail = detailTxt.trim())
                            vm.addScore(h, ent)
                            h = h.copy(scores = h.scores + ent)
                            showAddScore = false
                        }
                        Ghost("Cancel", Modifier.fillMaxWidth()) { showAddScore = false }
                    }
                }
            }

            Panel {
                Cap("Vitals / observations"); Spacer(Modifier.height(4.dp))
                T("Timestamped entries. Included in backup/export/report.", Mu, 12)
                Spacer(Modifier.height(8.dp))
                if (h.vitals.isEmpty()) T("No vitals recorded yet.", Mu, 12)
                h.vitals.sortedByDescending { it.at }.take(8).forEach { v ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T("${fmt(v.at)} · T ${v.temp.ifBlank { "-" }} HR ${v.hr.ifBlank { "-" }} RR ${v.rr.ifBlank { "-" }} BP ${v.bp.ifBlank { "-" }} SpO2 ${v.spo2.ifBlank { "-" }}", Tx, 12, FontWeight.Bold)
                            if (v.note.isNotBlank()) T(v.note, Mu, 11)
                        }
                        Box(Modifier.clickable { vm.removeVital(h, v.id); h = h.copy(vitals = h.vitals.filter { it.id != v.id }) }.padding(8.dp)) { T("✕", Mu, 13) }
                    }
                }
                var showVital by remember { mutableStateOf(false) }
                Spacer(Modifier.height(6.dp))
                Ghost("＋ Add vitals", Modifier.fillMaxWidth()) { showVital = true }
                if (showVital) {
                    var temp by remember { mutableStateOf("") }; var hr by remember { mutableStateOf("") }; var rr by remember { mutableStateOf("") }
                    var bp by remember { mutableStateOf("") }; var spo2 by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
                    Sheet("Add vitals/obs", "Record a timestamped observation.", { showVital = false }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(temp, { temp = it }, "Temp", Modifier.weight(1f)); Field(hr, { hr = it }, "HR", Modifier.weight(1f)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(rr, { rr = it }, "RR", Modifier.weight(1f)); Field(bp, { bp = it }, "BP", Modifier.weight(1f)); Field(spo2, { spo2 = it }, "SpO2", Modifier.weight(1f)) }
                        Field(note, { note = it }, "Note (optional)", Modifier.fillMaxWidth(), single = false, min = 2)
                        Btn("Save vitals", Modifier.fillMaxWidth(), enabled = listOf(temp,hr,rr,bp,spo2,note).any { it.isNotBlank() }) {
                            val v = VitalEntry(temp = temp.trim(), hr = hr.trim(), rr = rr.trim(), bp = bp.trim(), spo2 = spo2.trim(), note = note.trim())
                            vm.addVital(h, v); h = h.copy(vitals = (h.vitals + v).sortedByDescending { it.at }); showVital = false
                        }
                        Ghost("Cancel", Modifier.fillMaxWidth()) { showVital = false }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                "SBAR".forEachIndexed { i, c ->
                    val s = listOf(sec(h.sbar.s), sec(h.sbar.b), sec(h.sbar.a), sec(h.sbar.r, true))[i]
                    val secText = if (fullText) listOf(h.sbar.s,h.sbar.b,h.sbar.a,h.sbar.r)[i].ifBlank {
                        composeSection(i, sFields(i).associate { it.key to (fieldState["$i|${it.key}"] ?: "") }, true)
                    } else composeSection(i, sFields(i).associate { it.key to (fieldState["$i|${it.key}"] ?: "") }, true)
                    val missing = (i == 0 && secText.isBlank()) || (i == 3 && h.rNeedsIf() && !secText.contains("if", true))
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T(names[k], cols[k], 18, FontWeight.Bold); T(hints[k], Mu, 12) }
                    TextButton({
                        if (fullText) { // switching back to boxes: parse current text
                            loadBoxesFromText(); fullText = false
                        } else { syncFromBoxes(); fullText = true }
                    }) { Text(if (fullText) "Boxed fields" else "Edit full text") }
                }
                Spacer(Modifier.height(8.dp))
                if (fullText) {
                    val txt = listOf(h.sbar.s, h.sbar.b, h.sbar.a, h.sbar.r)[k]
                    Field(txt, { setRaw(it) }, names[k], Modifier.fillMaxWidth(), single = false, min = 6)
                    Spacer(Modifier.height(6.dp))
                    T("Free text mode. Switch to boxed fields to use guided inputs.", Mu, 11)
                } else {
                    T("Fill the boxes you know. Any box left empty will use a normal default in the handover.", Mu, 12)
                    Spacer(Modifier.height(8.dp))
                    sFields(k).forEach { f ->
                        val v = fieldState["$k|${f.key}"] ?: ""
                        Field(v, { fieldState["$k|${f.key}"] = it; syncFromBoxes() }, f.label, Modifier.fillMaxWidth(), single = f.min == 1, min = f.min)
                        T(if (f.def.isBlank()) "Optional." else "If empty: ${f.def}", Mu, 11)
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("Example", Pr, 12, FontWeight.Bold, mod = Modifier.weight(1f))
                        TextButton({
                            val ex = templates[k].trim()
                            if (fullText) { if ((listOf(h.sbar.s,h.sbar.b,h.sbar.a,h.sbar.r)[k]).isBlank()) setRaw(ex) }
                            else {
                                val cur = composeSection(k, sFields(k).associate { it.key to (fieldState["$k|${it.key}"] ?: "") }, false)
                                if (cur.isBlank()) { parseSection(k, ex).forEach { (kk,vv) -> fieldState["$k|$kk"] = vv }; syncFromBoxes() }
                            }
                        }) { Text("Use example") }
                    }
                    T(templates[k], Mu, 12)
                }
            }
            if (k == 3) Panel {
                Cap("Handoff tasks for next shift"); Spacer(Modifier.height(4.dp))
                T("Add what the receiving shift should do. Mark done from the Tasks tab when completed.", Mu, 12)
                Spacer(Modifier.height(6.dp))
                h.tasks.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(if (t.done) CA else S2).border(1.dp, if (t.done) CA else Line, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                            if (t.done) T("✓", On, 12, FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(t.text, if (t.done) Mu else Tx, 14, deco = if (t.done) TextDecoration.LineThrough else TextDecoration.None)
                            T(if (t.done) "Completed" else (t.from?.let { "Carried from ${it.label}" } ?: "For receiving shift"), Mu, 11)
                        }
                        Box(Modifier.clickable { h = h.copy(tasks = h.tasks.filter { it.id != t.id }) }.padding(8.dp)) { T("✕", Mu, 13) }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(nt, { nt = it }, "Add task for next shift", Modifier.weight(1f))
                    TextButton({ if (nt.isNotBlank()) { h = h.copy(tasks = h.tasks + Task(text = nt.trim(), from = h.shift)); nt = "" } }) { Text("Add") }
                }
                if (h.bed.isNotBlank() || h.ward.isNotBlank()) {
                    var showCarry by remember { mutableStateOf(false) }
                    var showTpl by remember { mutableStateOf(false) }
                    val templates by vm.templates.collectAsState()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ showCarry = true }) { Text("Carry forward from previous") }
                        TextButton({ showTpl = true }) { Text("Apply template") }
                    }
                    if (showCarry) Sheet("Carry forward", "Pick a previous handover to carry SBAR/tasks/scores/vitals into this draft.", { showCarry = false }) {
                        val cands = vm.carryForwardCandidates(h).take(12)
                        if (cands.isEmpty()) T("No previous handovers found for this ward.", Mu, 13)
                        cands.forEach { src ->
                            Panel(click = {
                                val before = h.tasks.size
                                h = vm.carryFrom(src, h)
                                val added = (h.tasks.size - before).coerceAtLeast(0)
                                msg = "Carried forward from ${src.shift.label} bed ${src.bed}" + if (added > 0) " (+$added task${if (added==1) "" else "s"})" else ""
                                showCarry = false
                            }) {
                                T("Bed ${src.bed} · ${src.patient.ifBlank { "Unnamed" }} · ${src.shift.label} ${src.date}", Tx, 14, FontWeight.Bold)
                                T("${src.tasks.count { !it.done }} open tasks · ${src.scores.size} scores · ${src.vitals.size} vitals · ${src.effectiveAcuity.name.lowercase()}", Mu, 12)
                            }
                        }
                    }
                    if (showTpl) Sheet("Apply checklist template", "Add template tasks for the receiving shift. Existing tasks are kept.", { showTpl = false }) {
                        val matching = templates.filter { it.wardId.isBlank() || it.wardId == h.ward }
                        if (matching.isEmpty()) T("No templates yet. Create one in Settings > Checklist templates.", Mu, 13)
                        matching.forEach { t ->
                            Panel(click = {
                                val before = h.tasks.size
                                h = vm.applyTemplate(h, t.id)
                                val added = (h.tasks.size - before).coerceAtLeast(0)
                                msg = if (added > 0) "Applied ${t.name} (+$added task${if (added==1) "" else "s"})" else "Template has no new tasks"
                                showTpl = false
                            }) {
                                T(t.name, Tx, 14, FontWeight.Bold)
                                T("${if (t.wardId.isBlank()) "All wards" else vm.wardLabel(t.wardId)} · ${t.role.ifBlank { "Any role" }} · ${t.tasks.size} task(s)", Mu, 12)
                            }
                        }
                    }
                }
            }
            val preview = if (fullText) h.copy(sbar = normalizeSbarForSave(h.sbar)) else normalized()
            LinearProgressIndicator({ preview.score / 8f }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)), CA, S3)
            T("Completeness ${preview.score}/8 · v${h.version} · ${h.status.name.lowercase()}", Mu, 12)
            if (h.givenBy != null) T("Given by ${h.givenBy}  ${h.givenAt?.let { fmt(it) } ?: ""}", Mu, 11)
            if (h.receivedBy != null) T("Received by ${h.receivedBy}${if (h.readBack) " (read-back ✓)" else ""}", Mu, 11)
            if (clash) T("Bed ${h.bed} already has a handover for this shift. Open it from the list instead.", CB, 12)
            if (msg.isNotBlank()) T(msg, if (msg.contains("required", true) || msg.contains("must", true)) CS else CA, 12)
            T("Communication aid only — not a medical record.", Mu, 11)
        }
        Row(Modifier.fillMaxWidth().background(S1).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Ghost("Save draft", Modifier.weight(1f)) {
                val nh = if (fullText) h.copy(sbar = normalizeSbarForSave(h.sbar)) else normalized()
                if (nh.bed != h.bed || nh.ward != h.ward) h = nh
                if (nh.id != originalId && saved.any { it.id == nh.id }) msg = "That bed already exists for this shift"
                else if (vm.save(nh, originalId)) { h = nh; originalId = nh.id; Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show(); back() }
                else msg = "Bed and a ward are required"
            }
            Btn("Give & share", Modifier.weight(1f), enabled = h.bed.isNotBlank() && h.patient.isNotBlank() && !clash) {
                val nh = if (fullText) h.copy(sbar = normalizeSbarForSave(h.sbar)) else normalized()
                h = nh
                val err = vm.give(nh, originalId)
                if (err != null) { msg = err; if (err.contains("Situation")) k = 0; if (err.contains("Recommendation")) k = 3 }
                else { originalId = nh.id; msg = ""; share() }
            }
        }
    }
}
