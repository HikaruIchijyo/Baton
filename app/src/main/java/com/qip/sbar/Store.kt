package com.qip.sbar

import android.app.Application
import android.util.Base64
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.*
import java.security.MessageDigest
import java.util.zip.*

@Serializable data class LogEntry(val ts: Long, val text: String, val hash: String)

@Serializable data class AppState(
    val items: List<Handover> = emptyList(),
    val log: List<LogEntry> = emptyList(),
    val profile: Profile = Profile(),
    val wardId: String = "4B",
    val shift: Shift = Shift.DAY
)

class QipVm(app: Application) : AndroidViewModel(app) {
    val wards = mutableStateListOf(Ward("ER", "Emergency", "ER"), Ward("4B", "Medicine 4B", "IPD"), Ward("5A", "Surgery 5A", "IPD"), Ward("ICU", "ICU", "ICU"))
    var ward by mutableStateOf(wards.first())
        private set
    var shift by mutableStateOf(Shift.DAY)
        private set
    var profile by mutableStateOf(Profile())
    val items = mutableStateListOf<Handover>()
    val inbox = mutableStateListOf<Handover>()
    val conflicts = mutableStateListOf<Pair<Handover, Handover>>()
    val log = mutableStateListOf<LogEntry>()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }
    private val ser = ListSerializer(Handover.serializer())
    private val flags = Base64.NO_WRAP or Base64.URL_SAFE
    private val file = File(app.filesDir, "baton-state.json")

    val me: String get() = profile.name.trim().ifBlank { "Unnamed" }
    val meLabel: String get() = profile.name.trim().ifBlank { "Unnamed" }.let { n -> val r = profile.role.trim(); if (r.isBlank()) n else "$r $n" }

    init { load() }

    fun ensureWard(name: String, type: String = "IPD"): Ward {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return ward
        val existing = wards.firstOrNull { it.id.equals(trimmed, true) || it.name.equals(trimmed, true) }
        if (existing != null) { ward = existing; touch(); return existing }
        val w = Ward(id = trimmed.uppercase().replace("\\s+".toRegex(), "-"), name = trimmed, type = type)
        wards.add(w); ward = w; note("Ward added: ${w.name} (${w.type})"); touch(); return w
    }

    private fun load() {
        try {
            if (file.exists()) {
                val st = json.decodeFromString(AppState.serializer(), file.readText())
                items.clear(); items.addAll(st.items)
                log.clear(); log.addAll(st.log)
                profile = st.profile
                val savedWard = st.wardId
                val found = wards.firstOrNull { it.id == savedWard }
                if (found != null) ward = found else if (savedWard.isNotBlank()) {
                    val w = Ward(savedWard, savedWard, "IPD"); wards.add(w); ward = w
                }
                shift = st.shift
                // restore any wards referenced by items that aren't in list
                items.map { it.ward }.distinct().forEach { wid ->
                    if (wid.isNotBlank() && wards.none { it.id == wid }) wards.add(Ward(wid, wid, "IPD"))
                }
                persist()
            } else {
                // fresh install: no mock data
                persist()
            }
        } catch (_: Exception) {
            // keep what we can; no mock data
            persist()
        }
    }

    private fun persist() {
        try {
            val st = AppState(items.toList(), log.toList(), profile, ward.id, shift)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(AppState.serializer(), st))
            if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        } catch (_: Exception) { /* best-effort local persistence */ }
    }

    private fun touch() { persist() }

    fun selectWard(w: Ward) { ward = w; touch() }
    fun selectShift(s: Shift) { shift = s; touch() }
    fun updateProfile(p: Profile) { profile = p; note("Profile set to ${meLabel}"); touch() }

    // Append-only, hash-chained audit log
    fun note(t: String) {
        val prev = log.lastOrNull()?.hash ?: ""; val ts = System.currentTimeMillis()
        log.add(LogEntry(ts, t, sha(prev + t + ts)))
    }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(6)

    fun save(h: Handover, originalId: String = h.id): Boolean {
        if (h.bed.isBlank()) return false
        if (h.ward.isBlank()) return false
        // if bed/ward/shift changed, move the record (new id)
        if (originalId != h.id) {
            val oldIdx = items.indexOfFirst { it.id == originalId }
            val oldVer = if (oldIdx >= 0) items[oldIdx].version else h.version
            if (oldIdx >= 0) items.removeAt(oldIdx)
            val fixed = h.copy(version = maxOf(oldVer, h.version))
            val i = items.indexOfFirst { it.id == fixed.id }
            if (i >= 0) items[i] = fixed.copy(version = maxOf(items[i].version, fixed.version) + 1) else items.add(fixed)
            note("Bed ${h.bed} moved/edited by $me")
        } else {
            val i = items.indexOfFirst { it.id == h.id }
            if (i >= 0) {
                val nextV = (maxOf(items[i].version, h.version) + 1)
                items[i] = h.copy(version = nextV)
                note("Bed ${h.bed} edited v$nextV by $me")
            } else {
                val fixed = if (h.version < 1) h.copy(version = 1) else h
                items.add(fixed); note("Bed ${h.bed} created by $me")
            }
        }
        touch(); return true
    }

    fun give(h: Handover, originalId: String = h.id): String? {
        h.canGive()?.let { return it }
        if (originalId != h.id) {
            val oldIdx = items.indexOfFirst { it.id == originalId }
            if (oldIdx >= 0) items.removeAt(oldIdx)
        }
        val i = items.indexOfFirst { it.id == h.id }
        val nextV = if (i >= 0) maxOf(items[i].version, h.version) + 1 else maxOf(1, h.version)
        val given = h.copy(status = Status.GIVEN, givenBy = meLabel, givenAt = System.currentTimeMillis(), version = nextV)
        if (i >= 0) items[i] = given else items.add(given)
        shift = h.shift; ward = wards.firstOrNull { it.id == h.ward } ?: ward
        note("Bed ${h.bed} (${h.ward} ${h.shift.label}) given by $meLabel v$nextV")
        touch(); return null
    }

    fun acknowledge(h: Handover, readBack: Boolean) {
        inbox.removeAll { it.id == h.id }
        val i = items.indexOfFirst { it.id == h.id }
        val base = if (i >= 0) items[i] else h
        val rcv = base.copy(status = Status.RECEIVED, receivedBy = meLabel, readBack = readBack,
            givenBy = base.givenBy ?: h.givenBy, givenAt = base.givenAt ?: h.givenAt,
            version = maxOf(base.version, h.version))
        if (i >= 0) items[i] = rcv else items.add(rcv)
        note("Bed ${h.bed} received by $meLabel, read-back=$readBack")
        touch()
    }

    fun toggle(h: Handover, t: Task) {
        val i = items.indexOfFirst { it.id == h.id }; if (i < 0) return
        val cur = items[i]
        val done = !t.done
        items[i] = cur.copy(tasks = cur.tasks.map { if (it.id == t.id) it.copy(done = done) else it }, version = cur.version + 1)
        note("Bed ${h.bed} task '${t.text.take(28)}' ${if (done) "done" else "reopened"} by $me")
        touch()
    }

    fun delete(h: Handover) {
        items.removeAll { it.id == h.id }
        inbox.removeAll { it.id == h.id }
        conflicts.removeAll { it.first.id == h.id || it.second.id == h.id }
        note("Bed ${h.bed} (${h.ward} ${h.shift.label}) deleted by $me")
        touch()
    }

    fun resolve(pair: Pair<Handover, Handover>, keep: Handover) {
        conflicts.removeAll { it.first.id == pair.first.id && it.second.id == pair.second.id }
        val i = items.indexOfFirst { it.id == keep.id }
        val merged = keep.copy(version = maxOf(pair.first.version, pair.second.version) + 1)
        if (i >= 0) items[i] = merged else items.add(merged)
        note("Conflict Bed ${keep.bed} resolved by $me (kept v${keep.version})")
        touch()
    }

    /** Carry unfinished tasks from previous same-ward/bed handover into this draft (no duplicates). */
    fun carryForward(draft: Handover): Handover {
        if (draft.bed.isBlank()) return draft
        val prev = items.filter { it.ward == draft.ward && it.bed == draft.bed && it.id != draft.id }
            .sortedWith(compareByDescending<Handover> { it.date }.thenByDescending { it.shift.ordinal })
            .firstOrNull() ?: return draft
        val open = prev.tasks.filter { !it.done }
        val existing = draft.tasks.map { it.text.trim().lowercase() }.toSet()
        val add = open.filter { it.text.trim().lowercase() !in existing }.map { it.copy(id = java.util.UUID.randomUUID().toString(), done = false, from = prev.shift) }
        if (add.isEmpty()) return draft
        note("Bed ${draft.bed} carried ${add.size} open task(s) from ${prev.shift.label}")
        val out = draft.copy(tasks = draft.tasks + add)
        // don't persist draft change here except audit; editor will save
        touch(); return out
    }

    fun pendingCount(h: Handover): Int = h.tasks.count { !it.done }

    // ---- Serverless sharing: JSON -> gzip -> base64 -> QR frames ----
    fun payload(s: Shift): String {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(json.encodeToString(ser, items.filter { h -> h.shift == s && h.ward == ward.id }).toByteArray()) }
        return Base64.encodeToString(bos.toByteArray(), flags)
    }
    fun frames(p: String, n: Int = 700): List<String> = p.chunked(n).let { c -> if (c.isEmpty()) listOf("") else c.mapIndexed { i, d -> "QIP1:$i:${c.size}:$d" } }

    fun import(p: String): String = try {
        val clean = p.trim()
        val raw = GZIPInputStream(ByteArrayInputStream(Base64.decode(clean, flags))).readBytes().decodeToString()
        var n = 0; var merged = 0
        json.decodeFromString(ser, raw).forEach { h ->
            val mine = items.firstOrNull { it.id == h.id }
            val inInbox = inbox.indexOfFirst { it.id == h.id }
            when {
                mine == null && inInbox < 0 -> { inbox.add(h); n++ }
                mine == null -> {
                    val ex = inbox[inInbox]
                    if (ex == h) { /* identical */ }
                    else if (h.version > ex.version || (h.version == ex.version && h.status.ordinal >= ex.status.ordinal)) { inbox[inInbox] = h; merged++ }
                    else { /* keep newer existing */ }
                }
                mine == h -> { /* identical, ignore */ }
                h.version > mine.version && h.status.ordinal >= mine.status.ordinal -> {
                    val i = items.indexOfFirst { it.id == h.id }; if (i >= 0) items[i] = h; merged++
                }
                mine.version > h.version && mine.status.ordinal >= h.status.ordinal -> { /* keep local */ }
                else -> {
                    if (conflicts.none { it.first.id == h.id || it.second.id == h.id }) conflicts.add(mine to h)
                }
            }
        }
        note("Imported payload: $n new, $merged updated")
        persist()
        when { n == 0 && merged == 0 && conflicts.isEmpty() -> "Nothing new to import"; n == 0 && merged == 0 -> "Conflicts need review"; else -> "Imported $n new, $merged updated" }
    } catch (_: Exception) { "Invalid payload" }

    // ---- export helpers ----
    fun reportCsv(): String = buildString {
        appendLine("ward,date,shift,bed,patient,severity,status,givenBy,receivedBy,readBack,score,openTasks,version")
        items.sortedWith(compareBy(Handover::ward).thenBy { it.date }.thenBy { it.shift.ordinal }.thenBy { it.bed }).forEach { h ->
            fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
            appendLine(listOf(q(h.ward), q(h.date), q(h.shift.label), q(h.bed), q(h.patient), q(h.sev.name), q(h.status.name), q(h.givenBy), q(h.receivedBy), h.readBack.toString(), h.score.toString(), pendingCount(h).toString(), h.version.toString()).joinToString(","))
        }
    }

    fun logCsv(): String = buildString {
        appendLine("time,text,hash")
        log.forEach { e -> val t = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(e.ts)); appendLine("\"$t\",\"${e.text.replace("\"", "\"\"")}\",\"${e.hash}\"") }
    }

    fun reportText(): String = buildString {
        val n = items.size.coerceAtLeast(1)
        appendLine("Baton QIP-SBAR report")
        appendLine("Generated: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())}")
        appendLine("By: $meLabel")
        appendLine()
        appendLine("Handovers: ${items.size}")
        appendLine("Avg completeness: %.1f / 8".format(items.sumOf { it.score } / n.toFloat()))
        fun avg(f: (Handover) -> Int) = items.sumOf { f(it) } / n.toFloat()
        appendLine("  Situation: %.2f/2".format(avg { sec(it.sbar.s) }))
        appendLine("  Background: %.2f/2".format(avg { sec(it.sbar.b) }))
        appendLine("  Assessment: %.2f/2".format(avg { sec(it.sbar.a) }))
        appendLine("  Recommendation: %.2f/2".format(avg { sec(it.sbar.r, true) }))
        val given = items.count { it.status != Status.DRAFT }.coerceAtLeast(1)
        val rcv = items.filter { it.status == Status.RECEIVED }
        appendLine("Acknowledged: ${rcv.size}/$given (${100 * rcv.size / given}%)")
        appendLine("Read-back: ${rcv.count { it.readBack }}/${rcv.size.coerceAtLeast(1)} (${100 * rcv.count { it.readBack } / rcv.size.coerceAtLeast(1)}%)")
        appendLine()
        Shift.values().forEach { s ->
            val l = items.filter { it.shift == s }
            if (l.isNotEmpty()) appendLine("${s.label}: %.1f/8 over ${l.size} handovers".format(l.sumOf { it.score } / l.size.toFloat()))
        }
        appendLine()
        appendLine("Audit log:")
        log.forEach { e -> val t = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(e.ts)); appendLine("[$t] ${e.text} #${e.hash}") }
    }

}

/** Feed scanned QR strings; returns the full payload once all frames are in. */
class QrAssembler {
    private val parts = sortedMapOf<Int, String>(); private var total = 0
    fun add(s: String): String? {
        val p = s.split(":", limit = 4); if (p.size < 4 || p[0] != "QIP1") return null
        val idx = p[1].toIntOrNull() ?: return null
        val tot = p[2].toIntOrNull() ?: return null
        if (tot <= 0) return null
        if (total == 0) total = tot
        if (tot != total) { parts.clear(); total = tot }
        parts[idx] = p[3]
        return if (parts.size == total) (0 until total).mapNotNull { parts[it] }.joinToString("").takeIf { parts.size == total } else null
    }
    fun reset() { parts.clear(); total = 0 }
    fun progress(): Pair<Int, Int> = parts.size to total
}
