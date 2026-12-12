package com.qip.sbar

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.*
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** v0.1.x kept everything in baton-state.json. It is imported into Room once, then renamed. */
@Serializable private data class LegacyState(
    val items: List<Handover> = emptyList(), val log: List<LogEntry> = emptyList(),
    val profile: Profile = Profile(), val wardId: String = ""
)

@OptIn(ExperimentalCoroutinesApi::class)
class QipVm(app: Application) : AndroidViewModel(app) {
    private val ctx: Context = app.applicationContext
    private val dao = BatonDb.get(app).dao()
    private val io = Executors.newSingleThreadExecutor().asCoroutineDispatcher() // one writer = ordered writes
    private val prefs = app.getSharedPreferences("baton", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val ser = ListSerializer(Handover.serializer())
    private val flags = Base64.NO_WRAP or Base64.URL_SAFE
    private fun bg(block: suspend () -> Unit) { viewModelScope.launch(io) { try { block() } catch (_: Exception) { } } }
    val deviceId: String = prefs.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() }
    private fun nowMs() = System.currentTimeMillis()
    private fun touch(h: Handover) = h.copy(updatedAt = nowMs(), updatedBy = meLabel, version = if (h.updatedAt == 0L) h.version else h.version)
    private fun touch(c: QipCycle) = c.copy(updatedAt = nowMs())
    private fun touch(t: ChecklistTemplate) = t.copy(updatedAt = nowMs())

    var ready by mutableStateOf(false)
        private set
    var profile by mutableStateOf(Profile())
        private set
    var date by mutableStateOf(Shifts.date())
        private set
    var shift by mutableStateOf(Shifts.current())
        private set
    var ward by mutableStateOf<Ward?>(null)
        private set
    val wards = mutableStateListOf<Ward>()
    val inbox = mutableStateListOf<Handover>()
    val conflicts = mutableStateListOf<Pair<Handover, Handover>>()
    var pendingSyncPayload by mutableStateOf<String?>(null)
    var pendingSyncFrom by mutableStateOf<String?>(null)
    fun queueIncomingSync(payload: String, from: String? = null) {
        viewModelScope.launch(Dispatchers.Main) {
            pendingSyncPayload = payload
            pendingSyncFrom = from
        }
    }

    private val dateKey = MutableStateFlow(date.toString())
    /** Only the selected day is observed by the UI. */
    val day: StateFlow<List<Handover>> = dateKey.flatMapLatest { dao.observeDay(it) }
        .map { l -> l.map { it.toModel() } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** Full history (reports, sharing, conflict checks). */
    val all: StateFlow<List<Handover>> = dao.observeAll()
        .map { l -> l.map { it.toModel() } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val log: StateFlow<List<LogEntry>> = dao.observeLog()
        .map { l -> l.map { LogEntry(it.ts, it.text, it.hash) } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cycles: StateFlow<List<QipCycle>> = dao.observeCycles()
        .map { l -> l.map { it.toModel() } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val templates: StateFlow<List<ChecklistTemplate>> = dao.observeTemplates()
        .map { l -> l.map { it.toModel() } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var backupAuto by mutableStateOf(prefs.getBoolean("backup_auto", false))
        private set
    var backupUri by mutableStateOf(prefs.getString("backup_uri", null))
        private set
    var backupLast by mutableStateOf(prefs.getLong("backup_last", 0L))
        private set
    var backupError by mutableStateOf<String?>(prefs.getString("backup_error", null))
        private set
    var backupHasPass by mutableStateOf(!prefs.getString("backup_pass", null).isNullOrBlank())
        private set
    var appLockEnabled by mutableStateOf(prefs.getBoolean("app_lock", false) && !prefs.getString("app_pin", null).isNullOrBlank())
        private set
    var appUnlocked by mutableStateOf(!(prefs.getBoolean("app_lock", false) && !prefs.getString("app_pin", null).isNullOrBlank()))
        private set
    var appLockError by mutableStateOf<String?>(null)
        private set
    var adminLockEnabled by mutableStateOf(prefs.getBoolean("admin_lock", false) && !prefs.getString("admin_pin", null).isNullOrBlank())
        private set
    var adminUnlocked by mutableStateOf(!(prefs.getBoolean("admin_lock", false) && !prefs.getString("admin_pin", null).isNullOrBlank()))
        private set
    var adminLockError by mutableStateOf<String?>(null)
        private set
    private var autoBackupJob: Job? = null
    @Volatile private var restoring = false

    val me: String get() = profile.name.trim().ifBlank { "Unnamed" }
    val meLabel: String get() = profile.role.trim().let { r -> if (r.isBlank()) me else "$r $me" }

    init { viewModelScope.launch { load(); maybeRunDailyAutoBackup(); ready = true } }

    private suspend fun load() {
        withContext(io) { migrateLegacy() }
        val p = withContext(io) { dao.profile() }
        var w = withContext(io) { dao.wards() }
        if (w.isEmpty()) {
            val er = WardRow("ER", "ER", "ER")
            withContext(io) { dao.putWard(er) }
            w = listOf(er)
        }
        val pend = withContext(io) { dao.pending() }
        if (p != null) {
            profile = Profile(p.name, p.role, runCatching { Shift.valueOf(p.shift) }.getOrDefault(Shift.DAY)); shift = profile.shift
        }
        wards.addAll(w.map { Ward(it.id, it.name, it.type) })
        ward = wards.firstOrNull { it.id == prefs.getString("ward", null) } ?: wards.firstOrNull()
        pend.forEach { r ->
            try {
                if (r.kind == "inbox") inbox.add(json.decodeFromString(Handover.serializer(), r.json))
                else json.decodeFromString(ser, r.json).let { if (it.size == 2) conflicts.add(it[0] to it[1]) }
            } catch (_: Exception) { }
        }
    }

    private suspend fun migrateLegacy() {
        val f = File(getApplication<Application>().filesDir, "baton-state.json")
        if (!f.exists()) return
        try {
            val st = json.decodeFromString(LegacyState.serializer(), f.readText())
            dao.putAll(st.items.map { it.toRow() })
            st.log.forEach { dao.addLog(LogRow(ts = it.ts, text = it.text, hash = it.hash)) }
            (st.items.map { it.ward } + st.wardId).filter { it.isNotBlank() }.distinct().forEach { id ->
                dao.putWard(WardRow(id, id, if (id.equals("ER", true)) "ER" else "IPD"))
            }
            if (st.profile.name.isNotBlank()) dao.putProfile(ProfileRow(1, st.profile.name, st.profile.role, st.profile.shift.name))
            f.renameTo(File(f.parentFile, "baton-state.json.migrated"))
        } catch (_: Exception) { }
    }

    // ---- selection ----
    fun selectWard(w: Ward) { ward = w; prefs.edit().putString("ward", w.id).apply() }
    fun selectShift(s: Shift) { shift = s }
    fun goToDate(d: LocalDate) { date = d; dateKey.value = d.toString() }
    fun wardName(id: String): String = wards.firstOrNull { it.id == id }?.let { "${it.name} · ${it.type}" } ?: "Unknown ward"
    fun wardLabel(id: String): String = wards.firstOrNull { it.id == id }?.name ?: "Unknown ward"

    fun addWard(name: String, type: String): Ward? {
        val n = name.trim(); if (n.isBlank()) return null
        wards.firstOrNull { it.name.equals(n, true) || it.id.equals(n, true) }?.let { selectWard(it); return it }
        val w = Ward(n.uppercase().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifBlank { n }, n, type)
        wards.add(w); bg { dao.putWard(WardRow(w.id, w.name, w.type)) }
        note("Ward added: ${w.name} (${w.type})"); selectWard(w); scheduleAutoBackup(); return w
    }
    fun deleteWard(w: Ward) {
        wards.removeAll { it.id == w.id }
        bg { dao.deleteWard(w.id); markTombstone("ward", w.id) }
        if (ward?.id == w.id) {
            ward = wards.firstOrNull()
            ward?.let { prefs.edit().putString("ward", it.id).apply() } ?: prefs.edit().remove("ward").apply()
        }
        note("Ward removed from list: ${w.name} (${w.type})")
        scheduleAutoBackup()
    }
    fun updateProfile(p: Profile) {
        profile = p; shift = p.shift
        bg { dao.putProfile(ProfileRow(1, p.name, p.role, p.shift.name)) }
        note("Profile set to $meLabel on ${p.shift.label} shift")
        scheduleAutoBackup()
    }

    // ---- append-only, hash-chained audit log ----
    fun note(t: String) {
        val ts = System.currentTimeMillis()
        bg { val prev = dao.lastHash() ?: ""; dao.addLog(LogRow(ts = ts, text = t, hash = sha(prev + t + ts))) }
    }
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(6)

    private suspend fun markTombstone(type: String, id: String) {
        dao.putTombstone(Tombstone(id = id, type = type, deletedAt = nowMs(), by = meLabel).toRow())
    }
    fun markTombstoneBg(type: String, id: String) { bg { markTombstone(type, id) } }

    // ---- handover lifecycle ----
    fun save(h: Handover, originalId: String = h.id): Boolean {
        if (h.bed.isBlank() || h.ward.isBlank()) return false
        val cur = all.value
        val old = cur.firstOrNull { it.id == originalId }; val ex = cur.firstOrNull { it.id == h.id }
        val isNew = old == null && ex == null
        val out = h.copy(version = maxOf(old?.version ?: 0, ex?.version ?: 0, h.version) + (if (isNew) 0 else 1), updatedAt = nowMs(), updatedBy = meLabel)
        bg { if (originalId != h.id) { dao.deleteHandover(originalId); markTombstone("handover", originalId) }; dao.put(out.toRow()) }
        note(if (isNew) "Bed ${h.bed} created by $me" else "Bed ${h.bed} edited v${out.version} by $me")
        scheduleAutoBackup()
        return true
    }

    fun give(h: Handover, originalId: String = h.id): String? {
        h.canGive()?.let { return it }
        val cur = all.value
        val base = maxOf(cur.firstOrNull { it.id == originalId }?.version ?: 0, cur.firstOrNull { it.id == h.id }?.version ?: 0, h.version)
        val given = h.copy(status = Status.GIVEN, givenBy = meLabel, givenAt = System.currentTimeMillis(), version = base + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { if (originalId != h.id) { dao.deleteHandover(originalId); markTombstone("handover", originalId) }; dao.put(given.toRow()) }
        shift = h.shift; ward = wards.firstOrNull { it.id == h.ward } ?: ward
        runCatching { LocalDate.parse(h.date) }.getOrNull()?.let { goToDate(it) }
        note("Bed ${h.bed} (${h.ward} ${h.shift.label}) given by $meLabel v${given.version}")
        scheduleAutoBackup()
        return null
    }

    fun acknowledge(h: Handover, readBack: Boolean) {
        inbox.removeAll { it.id == h.id }; savePending()
        val base = all.value.firstOrNull { it.id == h.id } ?: h
        val rcv = base.copy(
            status = Status.RECEIVED, receivedBy = meLabel, readBack = readBack,
            givenBy = base.givenBy ?: h.givenBy, givenAt = base.givenAt ?: h.givenAt,
            version = maxOf(base.version, h.version) + 1, // bump so the giver accepts the receipt instead of flagging a conflict
            updatedAt = nowMs(), updatedBy = meLabel
        )
        bg { dao.put(rcv.toRow()) }
        note("Bed ${h.bed} received by $meLabel, read-back=$readBack")
        scheduleAutoBackup()
    }
    fun acknowledgeAll(readBack: Boolean) { inbox.toList().forEach { acknowledge(it, readBack) } }

    fun toggle(h: Handover, t: Task) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val done = !t.done
        val out = cur.copy(tasks = cur.tasks.map { if (it.id == t.id) it.copy(done = done) else it }, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} task '${t.text.take(28)}' ${if (done) "done" else "reopened"} by $me")
        scheduleAutoBackup()
    }

    fun addScore(h: Handover, s: ScoreEntry) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val out = cur.copy(scores = cur.scores + s, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} score added: ${s.label} ${s.value} by $me")
        scheduleAutoBackup()
    }
    fun removeScore(h: Handover, id: String) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val removed = cur.scores.firstOrNull { it.id == id } ?: return
        val out = cur.copy(scores = cur.scores.filter { it.id != id }, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} score removed: ${removed.label} by $me")
        scheduleAutoBackup()
    }

    fun addVital(h: Handover, v: VitalEntry) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val out = cur.copy(vitals = (cur.vitals + v).sortedByDescending { it.at }, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} vitals recorded by $me")
        scheduleAutoBackup()
    }
    fun removeVital(h: Handover, id: String) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val out = cur.copy(vitals = cur.vitals.filter { it.id != id }, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} vitals entry removed by $me")
        scheduleAutoBackup()
    }

    fun setAcuity(h: Handover, acuity: Acuity?) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val out = cur.copy(acuity = acuity, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} acuity set to ${acuity?.name ?: "auto"} by $me")
        scheduleAutoBackup()
    }
    fun archive(h: Handover, archived: Boolean) {
        val cur = all.value.firstOrNull { it.id == h.id } ?: return
        val out = cur.copy(archived = archived, archivedAt = if (archived) System.currentTimeMillis() else null, version = cur.version + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(out.toRow()) }
        note("Bed ${h.bed} ${if (archived) "archived/discharged" else "restored to active"} by $me")
        scheduleAutoBackup()
    }

    fun saveCycle(c: QipCycle) {
        val out = c.copy(updatedAt = nowMs())
        bg { dao.putCycle(out.toRow()) }
        note("QIP cycle saved: ${c.title}")
        scheduleAutoBackup()
    }
    fun deleteCycle(id: String) {
        val c = cycles.value.firstOrNull { it.id == id }
        bg { dao.deleteCycle(id); markTombstone("cycle", id) }
        note("QIP cycle deleted: ${c?.title ?: id}")
        scheduleAutoBackup()
    }

    fun saveTemplate(t: ChecklistTemplate) {
        val out = t.copy(updatedAt = nowMs())
        bg { dao.putTemplate(out.toRow()) }
        note("Checklist template saved: ${t.name}")
        scheduleAutoBackup()
    }
    fun deleteTemplate(id: String) {
        val t = templates.value.firstOrNull { it.id == id }
        bg { dao.deleteTemplate(id); markTombstone("template", id) }
        note("Checklist template deleted: ${t?.name ?: id}")
        scheduleAutoBackup()
    }

    fun applyTemplate(draft: Handover, templateId: String): Handover {
        val t = templates.value.firstOrNull { it.id == templateId } ?: return draft
        val have = draft.tasks.map { it.text.trim().lowercase() }.toSet()
        val add = t.tasks.filter { it.isNotBlank() && it.trim().lowercase() !in have }
            .map { Task(text = it.trim()) }
        if (add.isEmpty()) return draft
        note("Template applied: ${t.name} (${add.size} task(s))")
        return draft.copy(tasks = draft.tasks + add)
    }

    fun carryForwardCandidates(draft: Handover): List<Handover> {
        if (draft.ward.isBlank()) return emptyList()
        return all.value.filter { it.ward == draft.ward && it.id != draft.id && !it.archived && (it.tasks.isNotEmpty() || it.sbar.s.isNotBlank() || it.scores.isNotEmpty() || it.vitals.isNotEmpty()) }
            .sortedWith(compareByDescending<Handover> { it.date }.thenByDescending { it.shift.ordinal }.thenBy { it.bed })
    }
    fun carryFrom(source: Handover, draft: Handover): Handover {
        val have = draft.tasks.map { it.text.trim().lowercase() }.toSet()
        val add = source.tasks.filter { !it.done && it.text.trim().lowercase() !in have }
            .map { it.copy(id = java.util.UUID.randomUUID().toString(), done = false, from = source.shift) }
        val scores = if (draft.scores.isEmpty()) source.scores.map { it.copy(id = java.util.UUID.randomUUID().toString(), at = System.currentTimeMillis()) } else draft.scores
        val vitals = if (draft.vitals.isEmpty()) source.vitals.take(1).map { it.copy(id = java.util.UUID.randomUUID().toString(), at = System.currentTimeMillis()) } else draft.vitals
        val sbar = if (draft.sbar.s.isBlank() && draft.sbar.b.isBlank() && draft.sbar.a.isBlank() && draft.sbar.r.isBlank()) source.sbar else draft.sbar
        note("Bed ${draft.bed.ifBlank { source.bed }} carried forward from ${source.shift.label} bed ${source.bed}")
        return draft.copy(sbar = sbar, tasks = draft.tasks + add, scores = scores, vitals = vitals, acuity = draft.acuity ?: source.acuity)
    }

    fun reassignUnknownWard(fromWardId: String, toWardId: String) {
        if (fromWardId.isBlank() || toWardId.isBlank() || fromWardId == toWardId) return
        val targets = all.value.filter { it.ward == fromWardId }
        if (targets.isEmpty()) return
        bg {
            targets.forEach { h -> dao.put(h.copy(ward = toWardId, version = h.version + 1, updatedAt = nowMs(), updatedBy = meLabel).toRow()) }
        }
        note("Reassigned ${targets.size} handover(s) from unknown ward to ${wardLabel(toWardId)}")
        scheduleAutoBackup()
    }

    fun unknownWardIds(): List<String> = all.value.map { it.ward }.distinct().filter { id -> id.isNotBlank() && wards.none { it.id == id } }

    fun cycleProgress(c: QipCycle): Map<String, Any> {
        val items = cycleItems(c)
        val days = runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(c.startDate), LocalDate.parse(c.endDate)).toInt() + 1 }.getOrDefault(0)
        return mapOf("items" to items.size, "days" to days, "avg" to avgScore(items), "ack" to ackPct(items), "readback" to readBackPct(items))
    }

    fun delete(h: Handover) {
        inbox.removeAll { it.id == h.id }; conflicts.removeAll { it.first.id == h.id || it.second.id == h.id }; savePending()
        bg { dao.deleteHandover(h.id); markTombstone("handover", h.id) }
        note("Bed ${h.bed} (${h.ward} ${h.shift.label}) deleted by $me")
        scheduleAutoBackup()
    }

    fun resolve(pair: Pair<Handover, Handover>, keep: Handover) {
        conflicts.removeAll { it.first.id == pair.first.id && it.second.id == pair.second.id }; savePending()
        val merged = keep.copy(version = maxOf(pair.first.version, pair.second.version) + 1, updatedAt = nowMs(), updatedBy = meLabel)
        bg { dao.put(merged.toRow()) }
        note("Conflict Bed ${keep.bed} resolved by $me (kept v${keep.version})")
        scheduleAutoBackup()
    }

    /** Copy unfinished tasks from the latest EARLIER handover of the same ward+bed into this draft. */
    fun carryForward(draft: Handover): Handover {
        if (draft.bed.isBlank()) return draft
        val prev = all.value.filter { it.ward == draft.ward && it.bed == draft.bed && (it.date < draft.date || (it.date == draft.date && it.shift.ordinal < draft.shift.ordinal)) }
            .maxWithOrNull(compareBy<Handover>({ it.date }, { it.shift.ordinal })) ?: return draft
        val have = draft.tasks.map { it.text.trim().lowercase() }.toSet()
        val add = prev.tasks.filter { !it.done && it.text.trim().lowercase() !in have }
            .map { it.copy(id = java.util.UUID.randomUUID().toString(), done = false, from = prev.shift) }
        if (add.isEmpty()) return draft
        note("Bed ${draft.bed} carried ${add.size} open task(s) from ${prev.shift.label}")
        return draft.copy(tasks = draft.tasks + add)
    }

    private fun savePending() {
        val inb = inbox.toList(); val cf = conflicts.toList()
        bg {
            dao.clearPending()
            inb.forEach { dao.putPending(PendingRow("in|${it.id}", "inbox", json.encodeToString(Handover.serializer(), it))) }
            cf.forEach { dao.putPending(PendingRow("cf|${it.first.id}", "conflict", json.encodeToString(ser, listOf(it.first, it.second)))) }
        }
    }

    // ---- Serverless sharing: JSON -> gzip -> base64 -> QR frames / Nearby ----
    /**
     * What gets shared. With includeEarlier (default) a handover for shift N carries every given/received
     * handover of the same day up to N: Evening -> Night also sends the Day (morning) data.
     */
    fun bundle(includeEarlier: Boolean, allWards: Boolean): List<Handover> = all.value.filter { h ->
        h.date == date.toString() && h.status != Status.DRAFT && (allWards || h.ward == ward?.id) &&
            (if (includeEarlier) h.shift.ordinal <= shift.ordinal else h.shift == shift)
    }.sortedWith(compareBy<Handover>({ it.shift.ordinal }, { it.ward }, { it.bed }))

    fun payload(list: List<Handover>): String {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(json.encodeToString(ser, list).toByteArray()) }
        return Base64.encodeToString(bos.toByteArray(), flags)
    }
    fun frames(p: String, n: Int = 700): List<String> = p.chunked(n).let { c -> if (c.isEmpty()) listOf("") else c.mapIndexed { i, d -> "QIP1:$i:${c.size}:$d" } }

    // ---- Device sync (encrypted payload, preview/apply, tombstones) ----
    @Serializable data class SyncReport(var handoversAdded:Int=0, var handoversUpdated:Int=0, var handoversDeleted:Int=0, var wardsAdded:Int=0, var wardsUpdated:Int=0, var wardsDeleted:Int=0, var cyclesAdded:Int=0, var cyclesUpdated:Int=0, var cyclesDeleted:Int=0, var templatesAdded:Int=0, var templatesUpdated:Int=0, var templatesDeleted:Int=0, var logsAdded:Int=0, var conflicts:Int=0, var skipped:Int=0) {
        fun total() = handoversAdded+handoversUpdated+handoversDeleted+wardsAdded+wardsUpdated+wardsDeleted+cyclesAdded+cyclesUpdated+cyclesDeleted+templatesAdded+templatesUpdated+templatesDeleted+logsAdded+conflicts
        fun summary(): String = "handovers +$handoversAdded ~$handoversUpdated -$handoversDeleted, wards +$wardsAdded ~$wardsUpdated -$wardsDeleted, cycles +$cyclesAdded ~$cyclesUpdated -$cyclesDeleted, templates +$templatesAdded ~$templatesUpdated -$templatesDeleted, audit +$logsAdded, conflicts $conflicts"
    }
    @Serializable data class SyncPreview(val deviceName:String="", val sentAt:Long=0L, val counts:Map<String,Int> = emptyMap(), val report:SyncReport = SyncReport())

    suspend fun buildSyncPayload(includeProfile: Boolean = false, includeLogs: Boolean = true): String = withContext(io) {
        val tomb = dao.tombstonesNow().map { it.toModel() }
        val p = SyncPayload(
            deviceId = deviceId,
            deviceName = meLabel,
            sentAt = nowMs(),
            wards = dao.wards().map { Ward(it.id, it.name, it.type) },
            handovers = dao.allHandoversNow().map { it.toModel() },
            cycles = dao.cyclesNow().map { it.toModel() },
            templates = dao.templatesNow().map { it.toModel() },
            log = if (includeLogs) dao.logNow().map { LogEntry(it.ts, it.text, it.hash) } else emptyList(),
            tombstones = tomb,
            profile = if (includeProfile) profile else null
        )
        encodeSyncPayload(p)
    }

    private fun encodeSyncPayload(p: SyncPayload): String {
        val plain = json.encodeToString(SyncPayload.serializer(), p).toByteArray(Charsets.UTF_8)
        // Encrypt with deviceId-derived key embedded? No - use a fixed sync envelope with random key wrapped by passphrase-less local transport marker.
        // For Nearby/LAN local sync we still encrypt payload at rest-in-transit as AES-GCM with a per-payload random key encoded in envelope (transport is local; this avoids plaintext QR/Nearby blobs).
        val keyBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain)
        val env = ByteArrayOutputStream()
        env.write("BATONSYNC1".toByteArray(Charsets.UTF_8))
        env.write(byteArrayOf(1)) // version
        env.write(iv)
        env.write(keyBytes)
        env.write(ct)
        val b64 = Base64.encodeToString(env.toByteArray(), flags)
        return "BSYNC1:$b64"
    }

    private fun decodeSyncPayload(raw: String): SyncPayload {
        val s = raw.trim()
        val b64 = when {
            s.startsWith("BSYNC1:") -> s.removePrefix("BSYNC1:")
            else -> s
        }
        val bytes = Base64.decode(b64, flags)
        val header = bytes.copyOfRange(0, 10).toString(Charsets.UTF_8)
        if (header != "BATONSYNC1") error("Not a Baton sync payload")
        val ver = bytes[10].toInt()
        if (ver != 1) error("Unsupported sync payload version")
        val iv = bytes.copyOfRange(11, 23)
        val key = bytes.copyOfRange(23, 55)
        val ct = bytes.copyOfRange(55, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ct)
        // Try sync payload first; fallback to legacy handover list payload wrapped as sync
        return runCatching { json.decodeFromString(SyncPayload.serializer(), plain.toString(Charsets.UTF_8)) }.getOrElse {
            // legacy list?
            val list = runCatching { json.decodeFromString(ser, plain.toString(Charsets.UTF_8)) }.getOrNull()
            if (list != null) SyncPayload(handovers = list, meta = mapOf("app" to "Baton", "kind" to "handover-list", "v" to "1"))
            else throw it
        }
    }

    fun isSyncPayload(p: String): Boolean = p.trim().startsWith("BSYNC1:")
    fun isHandoverPayload(p: String): Boolean = p.trim().startsWith("QIP1:") || (!p.trim().startsWith("BSYNC1:") && p.trim().isNotBlank())

    suspend fun previewSyncPayload(raw: String): SyncPreview = withContext(io) {
        val p = decodeSyncPayload(normalizeIncomingPayload(raw))
        val rep = dryRunSync(p)
        SyncPreview(deviceName = p.deviceName, sentAt = p.sentAt, counts = mapOf("wards" to p.wards.size, "handovers" to p.handovers.size, "cycles" to p.cycles.size, "templates" to p.templates.size, "logs" to p.log.size, "tombstones" to p.tombstones.size), report = rep)
    }

    private suspend fun dryRunSync(p: SyncPayload): SyncReport = withContext(io) {
        val r = SyncReport()
        val tomb = dao.tombstonesNow().map { it.toModel() }.associateBy { "${it.type}|${it.id}" }.toMutableMap()
        p.tombstones.forEach { t -> val k = "${t.type}|${t.id}"; val ex = tomb[k]; if (ex == null || t.deletedAt > ex.deletedAt) tomb[k] = t }
        val curH = dao.allHandoversNow().map { it.toModel() }.associateBy { it.id }
        val curC = dao.cyclesNow().map { it.toModel() }.associateBy { it.id }
        val curT = dao.templatesNow().map { it.toModel() }.associateBy { it.id }
        val curW = dao.wards().map { it.id }.toSet()
        val curLog = dao.logNow().map { "${it.ts}|${it.hash}|${it.text}" }.toSet()
        p.wards.forEach { w -> val del=tomb["ward|${w.id}"]; if (del!=null) return@forEach; val exW = dao.wards().firstOrNull{it.id==w.id}; if (exW==null) r.wardsAdded++ else if (exW.name!=w.name || exW.type!=w.type) r.wardsUpdated++ }
        p.handovers.forEach { h ->
            val del = tomb["handover|${h.id}"]; if (del != null && del.deletedAt >= (h.updatedAt.takeIf { it>0 } ?: 0L)) return@forEach
            val ex = curH[h.id]
            if (ex == null) { r.handoversAdded++; return@forEach }
            when (compareHandover(h, ex)) { 1 -> r.handoversUpdated++; -1 -> r.skipped++; else -> if (h != ex) r.conflicts++ else r.skipped++ }
        }
        p.cycles.forEach { c ->
            val del = tomb["cycle|${c.id}"]; if (del != null && del.deletedAt >= c.updatedAt) return@forEach
            val ex = curC[c.id]
            if (ex == null) { r.cyclesAdded++; return@forEach }
            when (compareStamp(c.updatedAt, c.createdAt, ex.updatedAt, ex.createdAt)) { 1 -> r.cyclesUpdated++; -1 -> r.skipped++; else -> if (c != ex) r.cyclesUpdated++ else r.skipped++ }
        }
        p.templates.forEach { t ->
            val del = tomb["template|${t.id}"]; if (del != null && del.deletedAt >= t.updatedAt) return@forEach
            val ex = curT[t.id]
            if (ex == null) { r.templatesAdded++; return@forEach }
            when (compareStamp(t.updatedAt, 0L, ex.updatedAt, 0L)) { 1 -> r.templatesUpdated++; -1 -> r.skipped++; else -> if (t != ex) r.templatesUpdated++ else r.skipped++ }
        }
        p.log.forEach { e -> if ("${e.ts}|${e.hash}|${e.text}" !in curLog) r.logsAdded++ }
        tomb.values.forEach { t ->
            when (t.type) {
                "handover" -> if (t.id in curH && t.deletedAt >= (curH[t.id]?.updatedAt ?: 0L)) r.handoversDeleted++
                "cycle" -> if (t.id in curC && t.deletedAt >= (curC[t.id]?.updatedAt ?: 0L)) r.cyclesDeleted++
                "template" -> if (t.id in curT && t.deletedAt >= (curT[t.id]?.updatedAt ?: 0L)) r.templatesDeleted++
                "ward" -> if (t.id in curW) r.wardsDeleted++
            }
        }
        r
    }

    private fun compareStamp(aUpd:Long,aCreate:Long,bUpd:Long,bCreate:Long): Int {
        val aa = if (aUpd>0) aUpd else aCreate
        val bb = if (bUpd>0) bUpd else bCreate
        return when { aa>bb -> 1; aa<bb -> -1; else -> 0 }
    }
    private fun compareHandover(incoming:Handover, existing:Handover): Int {
        if (incoming == existing) return 0
        if (incoming.version != existing.version) return if (incoming.version > existing.version) 1 else -1
        val byTime = compareStamp(incoming.updatedAt, incoming.givenAt ?: 0L, existing.updatedAt, existing.givenAt ?: 0L)
        if (byTime != 0) return byTime
        if (incoming.status.ordinal != existing.status.ordinal) return if (incoming.status.ordinal > existing.status.ordinal) 1 else -1
        return 0 // true conflict / equal rank different content
    }

    private fun normalizeIncomingPayload(raw: String): String {
        val s = raw.trim()
        if (s.startsWith("BSYNC1:") || s.startsWith("QIP1:")) return s
        // raw base64 gzip handover list legacy
        return s
    }

    suspend fun applySyncPayload(raw: String): String = withContext(io) {
        val normalized = normalizeIncomingPayload(raw)
        if (!isSyncPayload(normalized)) {
            // legacy handover payload
            return@withContext withContext(Dispatchers.Main) { import(normalized) }
        }
        val p = decodeSyncPayload(normalized)
        val r = SyncReport()
        val curTombs = dao.tombstonesNow().map { it.toModel() }.associateBy { "${it.type}|${it.id}" }.toMutableMap()
        fun newerTomb(t:Tombstone): Boolean { val k="${t.type}|${t.id}"; val ex=curTombs[k]; return ex == null || t.deletedAt >= ex.deletedAt }
        p.tombstones.forEach { t -> if (newerTomb(t)) { curTombs["${t.type}|${t.id}"] = t; dao.putTombstone(t.toRow()) } }

        val curWards = dao.wards().associateBy { it.id }.toMutableMap()
        p.wards.forEach { w ->
            val del = curTombs["ward|${w.id}"]
            if (del != null) {
                if (w.id in curWards) { dao.deleteWard(w.id); curWards.remove(w.id); r.wardsDeleted++ }
                return@forEach
            }
            val ex = curWards[w.id]
            if (ex == null) { dao.putWard(WardRow(w.id, w.name, w.type)); curWards[w.id] = WardRow(w.id, w.name, w.type); r.wardsAdded++ }
            else if (ex.name != w.name || ex.type != w.type) { dao.putWard(WardRow(w.id, w.name, w.type)); curWards[w.id] = WardRow(w.id, w.name, w.type); r.wardsUpdated++ }
        }
        curTombs.values.filter { it.type == "ward" }.forEach { t ->
            if (t.id in curWards) { dao.deleteWard(t.id); curWards.remove(t.id); r.wardsDeleted++ }
        }

        val curH = dao.allHandoversNow().map { it.toModel() }.associateBy { it.id }.toMutableMap()
        p.handovers.forEach { incoming ->
            val del = curTombs["handover|${incoming.id}"]
            val ex = curH[incoming.id]
            if (del != null && del.deletedAt >= (incoming.updatedAt.takeIf { it>0 } ?: incoming.givenAt ?: 0L)) {
                if (ex != null) { dao.deleteHandover(ex.id); r.handoversDeleted++; curH.remove(ex.id) }
                return@forEach
            }
            if (ex == null) {
                if (del != null && del.deletedAt >= (incoming.updatedAt.takeIf { it>0 } ?: incoming.givenAt ?: 0L)) { r.skipped++; return@forEach }
                dao.put(incoming.toRow()); curH[incoming.id] = incoming; r.handoversAdded++; return@forEach
            }
            when (compareHandover(incoming, ex)) {
                1 -> { dao.put(incoming.toRow()); curH[incoming.id] = incoming; r.handoversUpdated++ }
                -1 -> r.skipped++
                else -> {
                    if (incoming != ex) {
                        val dup = curH.values.any { it.id != ex.id && it.ward == incoming.ward && it.patient == incoming.patient && it.date == incoming.date && it.shift == incoming.shift && it.sbar == incoming.sbar && it.tasks == incoming.tasks && it.scores == incoming.scores && it.vitals == incoming.vitals }
                        if (dup) { r.skipped++ }
                        else {
                            // keep both: preserve existing, store incoming as conflict copy with a distinct bed (id is derived from ward|date|shift|bed)
                            val copyId = java.util.UUID.randomUUID().toString().take(6)
                            val copy = incoming.copy(bed = incoming.bed + "-sync-" + copyId, updatedAt = nowMs(), updatedBy = incoming.updatedBy.ifBlank { p.deviceName }, version = maxOf(ex.version, incoming.version) + 1)
                            dao.put(copy.toRow()); curH[copy.id] = copy; r.conflicts++; note("Sync conflict kept both copies for bed ${incoming.bed} (${incoming.ward})")
                        }
                    } else r.skipped++
                }
            }
        }
        // apply deletions against local records
        curTombs.values.filter { it.type == "handover" }.forEach { t -> val ex = curH[t.id]; if (ex != null && t.deletedAt >= ex.updatedAt) { dao.deleteHandover(t.id); curH.remove(t.id); r.handoversDeleted++ } }

        val curC = dao.cyclesNow().map { it.toModel() }.associateBy { it.id }.toMutableMap()
        p.cycles.forEach { c ->
            val del = curTombs["cycle|${c.id}"]; if (del != null && del.deletedAt >= c.updatedAt) { if (c.id in curC) { dao.deleteCycle(c.id); curC.remove(c.id); r.cyclesDeleted++ }; return@forEach }
            val ex = curC[c.id]
            if (ex == null) { if (del != null && del.deletedAt >= c.updatedAt) { r.skipped++; return@forEach }; dao.putCycle(c.toRow()); curC[c.id]=c; r.cyclesAdded++; return@forEach }
            val cmp = compareStamp(c.updatedAt, c.createdAt, ex.updatedAt, ex.createdAt)
            if (cmp >= 1 || (cmp == 0 && c != ex)) { dao.putCycle(c.toRow()); curC[c.id]=c; r.cyclesUpdated++ } else r.skipped++
        }
        curTombs.values.filter { it.type == "cycle" }.forEach { t -> val ex=curC[t.id]; if (ex!=null && t.deletedAt >= ex.updatedAt) { dao.deleteCycle(t.id); curC.remove(t.id); r.cyclesDeleted++ } }

        val curTpl = dao.templatesNow().map { it.toModel() }.associateBy { it.id }.toMutableMap()
        p.templates.forEach { t ->
            val del = curTombs["template|${t.id}"]; if (del != null && del.deletedAt >= t.updatedAt) { if (t.id in curTpl) { dao.deleteTemplate(t.id); curTpl.remove(t.id); r.templatesDeleted++ }; return@forEach }
            val ex = curTpl[t.id]
            if (ex == null) { if (del != null && del.deletedAt >= t.updatedAt) { r.skipped++; return@forEach }; dao.putTemplate(t.toRow()); curTpl[t.id]=t; r.templatesAdded++; return@forEach }
            val cmp = compareStamp(t.updatedAt, 0L, ex.updatedAt, 0L)
            if (cmp >= 1 || (cmp == 0 && t != ex)) { dao.putTemplate(t.toRow()); curTpl[t.id]=t; r.templatesUpdated++ } else r.skipped++
        }
        curTombs.values.filter { it.type == "template" }.forEach { t -> val ex=curTpl[t.id]; if (ex!=null && t.deletedAt >= ex.updatedAt) { dao.deleteTemplate(t.id); curTpl.remove(t.id); r.templatesDeleted++ } }

        val curLog = dao.logNow().map { "${it.ts}|${it.hash}|${it.text}" }.toMutableSet()
        p.log.forEach { e -> val k="${e.ts}|${e.hash}|${e.text}"; if (k !in curLog) { dao.addLog(LogRow(ts=e.ts,text=e.text,hash=e.hash)); curLog.add(k); r.logsAdded++ } }

        val wardsNow = dao.wards()
        withContext(Dispatchers.Main) {
            wards.clear(); wards.addAll(wardsNow.map { Ward(it.id, it.name, it.type) })
            if (ward == null || wards.none { it.id == ward?.id }) ward = wards.firstOrNull()
        }
        note("Sync applied from ${p.deviceName.ifBlank { "device" }}: ${r.summary()}")
        if (r.total() > 0) scheduleAutoBackup()
        "Sync applied: ${r.summary()}"
    }

    fun import(p: String): String = try {
        val normalized = normalizeIncomingPayload(p)
        if (normalized.startsWith("BSYNC1:")) {
            // synchronous wrapper for legacy callers; real UI should use applySyncPayload
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                "Sync payload detected — open Inbox and use Sync preview to apply"
            } else kotlinx.coroutines.runBlocking { applySyncPayload(normalized) }
        } else {
        val raw = GZIPInputStream(ByteArrayInputStream(Base64.decode(normalized, flags))).readBytes().decodeToString()
        var n = 0; var merged = 0
        val cur = all.value
        json.decodeFromString(ser, raw).forEach { h ->
            val mine = cur.firstOrNull { it.id == h.id }
            val inIdx = inbox.indexOfFirst { it.id == h.id }
            when {
                mine == null && inIdx < 0 -> { inbox.add(h.copy(updatedAt = if (h.updatedAt>0) h.updatedAt else nowMs())); n++ }
                mine == null -> {
                    val ex = inbox[inIdx]
                    if (ex != h && (h.version > ex.version || (h.version == ex.version && h.status.ordinal >= ex.status.ordinal))) { inbox[inIdx] = h; merged++ }
                }
                mine == h -> { }
                h.version > mine.version && h.status.ordinal >= mine.status.ordinal -> { bg { dao.put(h.copy(updatedAt = if (h.updatedAt>0) h.updatedAt else nowMs()).toRow()) }; merged++ }
                mine.version > h.version && mine.status.ordinal >= h.status.ordinal -> { }
                else -> if (conflicts.none { it.first.id == h.id }) conflicts.add(mine to h)
            }
        }
        savePending(); note("Imported payload: $n new, $merged updated")
        if (n > 0 || merged > 0) scheduleAutoBackup()
        when { n == 0 && merged == 0 && conflicts.isEmpty() -> "Nothing new to import"; n == 0 && merged == 0 -> "Conflicts need review"; else -> "Imported $n new, $merged updated" }
        }
    } catch (e: Exception) { "Invalid payload" }

    // ---- Backup (encrypted, default) ----
    @Serializable
    data class BackupFile(
        val meta: Map<String, String> = mapOf("app" to "Baton", "format" to "v2"),
        val wards: List<Ward> = emptyList(),
        val profile: Profile = Profile(),
        val handovers: List<Handover> = emptyList(),
        val log: List<LogEntry> = emptyList(),
        val cycles: List<QipCycle> = emptyList(),
        val templates: List<ChecklistTemplate> = emptyList()
    )

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        val sk = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
        return SecretKeySpec(sk.encoded, "AES")
    }

    // No-password mode: still encrypted (AES-GCM) using an app-local key stored on device.
    // This protects casual file access; use a password for portable/stronger protection.
    private fun localBackupSecret(): String {
        val k = "backup_local_secret"
        val existing = prefs.getString(k, null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val v = Base64.encodeToString(bytes, Base64.NO_WRAP)
        prefs.edit().putString(k, v).apply()
        return v
    }
    private fun backupKey(password: String?, salt: ByteArray, mode: Int): SecretKeySpec {
        val secret = when (mode) {
            2 -> localBackupSecret() // no-password local-device encryption
            else -> (password?.takeIf { it.isNotBlank() } ?: error("Password required for this backup"))
        }
        return deriveKey(secret, salt)
    }

    fun exportBackupEncrypted(password: String?): String {
        val pass = password?.takeIf { it.isNotBlank() }
        val mode = if (pass == null) 2 else 1
        val file = BackupFile(
            meta = mapOf("app" to "Baton", "format" to "v2", "createdAt" to stamp(System.currentTimeMillis()), "appVersion" to "0.4.0", "enc" to if (mode == 2) "local" else "password"),
            wards = wards.toList(),
            profile = profile,
            handovers = all.value,
            log = log.value,
            cycles = cycles.value,
            templates = templates.value
        )
        val plain = json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = backupKey(pass, salt, mode)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain)
        val out = ByteArrayOutputStream()
        out.write("BATON1".toByteArray(Charsets.UTF_8))
        out.write(byteArrayOf(mode.toByte())) // 1=password, 2=local no-password
        out.write(salt)
        out.write(iv)
        out.write(ct)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    suspend fun importBackupEncrypted(encoded: String, password: String?): String {
        return try {
            val bytes = Base64.decode(encoded.trim(), Base64.NO_WRAP)
            if (bytes.size < 6 + 1 + 16 + 12 + 16) return "Invalid backup file"
            val header = bytes.copyOfRange(0, 6).toString(Charsets.UTF_8)
            if (header != "BATON1") return "Invalid backup format"
            val mode = bytes[6].toInt()
            if (mode != 1 && mode != 2) return "Unsupported backup version"
            val salt = bytes.copyOfRange(7, 23)
            val iv = bytes.copyOfRange(23, 35)
            val ct = bytes.copyOfRange(35, bytes.size)
            val pass = password?.takeIf { it.isNotBlank() }
            if (mode == 1 && pass == null) return "Password required for this backup"
            val key = backupKey(pass, salt, mode)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = cipher.doFinal(ct)
            val file = json.decodeFromString(BackupFile.serializer(), plain.toString(Charsets.UTF_8))
            applyBackup(file)
            "Backup restored"
        } catch (e: Exception) {
            val needsPass = runCatching {
                val bytes = Base64.decode(encoded.trim(), Base64.NO_WRAP)
                bytes.size > 6 && bytes[6].toInt() == 1 && password.isNullOrBlank()
            }.getOrDefault(false)
            if (needsPass) "Password required for this backup"
            else "Restore failed: wrong password or corrupted backup"
        }
    }

    private suspend fun applyBackup(file: BackupFile) {
        withContext(io) {
            dao.clearHandovers()
            dao.clearLog()
            dao.clearWards()
            dao.clearPending()
            dao.clearCycles()
            dao.clearTemplates()
            dao.clearTombstones()
            file.wards.forEach { w -> dao.putWard(WardRow(w.id, w.name, w.type)) }
            dao.putProfile(ProfileRow(1, file.profile.name, file.profile.role, file.profile.shift.name))
            dao.putAll(file.handovers.map { it.toRow() })
            file.log.forEach { e -> dao.addLog(LogRow(ts = e.ts, text = e.text, hash = e.hash)) }
            file.cycles.forEach { dao.putCycle(it.toRow()) }
            file.templates.forEach { dao.putTemplate(it.toRow()) }
            val w = dao.wards()
            val p = dao.profile()
            withContext(Dispatchers.Main) {
                wards.clear()
                wards.addAll(w.map { Ward(it.id, it.name, it.type) })
                ward = wards.firstOrNull { it.id == prefs.getString("ward", null) } ?: wards.firstOrNull()
                if (p != null) profile = Profile(p.name, p.role, runCatching { Shift.valueOf(p.shift) }.getOrDefault(Shift.DAY))
                inbox.clear(); conflicts.clear()
            }
        }
        note("Backup restored from encrypted file")
    }

    // ---- file backup (encrypted, SAF) ----
    private fun prefsSave() = prefs.edit()
        .putBoolean("backup_auto", backupAuto)
        .putString("backup_uri", backupUri)
        .putLong("backup_last", backupLast)
        .putString("backup_error", backupError)
        .apply()

    private fun backupPassword(): String? = prefs.getString("backup_pass", null)?.takeIf { it.isNotBlank() }
    fun setBackupPassword(pass: String) {
        prefs.edit().putString("backup_pass", pass).apply(); backupHasPass = true; backupError = null; prefsSave()
    }
    fun clearBackupPassword() {
        prefs.edit().remove("backup_pass").apply(); backupHasPass = false
        backupError = null; prefsSave()
        // Keep auto-backup enabled if selected; future backups use local-device encryption mode.
        if (backupAuto) scheduleAutoBackup(immediate = false)
    }

    // ---- optional app lock (local PIN) ----
    fun setAppLockPin(pin: String): String {
        if (pin.length < 4) return "PIN must be at least 4 digits"
        prefs.edit().putString("app_pin", pin).putBoolean("app_lock", true).apply()
        appLockEnabled = true; appUnlocked = true; appLockError = null
        note("App lock enabled")
        return "App lock enabled"
    }
    fun disableAppLock() {
        prefs.edit().remove("app_pin").putBoolean("app_lock", false).apply()
        appLockEnabled = false; appUnlocked = true; appLockError = null
        note("App lock disabled")
    }
    fun lockNow() { if (appLockEnabled) { appUnlocked = false; appLockError = null } }
    fun unlockApp(pin: String): Boolean {
        val ok = pin == prefs.getString("app_pin", null)
        appUnlocked = ok || !appLockEnabled
        appLockError = if (ok || !appLockEnabled) null else "Wrong PIN"
        return ok
    }

    // ---- optional admin/settings PIN (local, controls who can change settings) ----
    fun setAdminPin(pin: String): String {
        if (pin.length < 4) return "PIN must be at least 4 digits"
        prefs.edit().putString("admin_pin", pin).putBoolean("admin_lock", true).apply()
        adminLockEnabled = true; adminUnlocked = true; adminLockError = null
        note("Admin settings PIN enabled")
        return "Admin settings PIN enabled"
    }
    fun disableAdminPin() {
        prefs.edit().remove("admin_pin").putBoolean("admin_lock", false).apply()
        adminLockEnabled = false; adminUnlocked = true; adminLockError = null
        note("Admin settings PIN disabled")
    }
    fun lockAdmin() { if (adminLockEnabled) { adminUnlocked = false; adminLockError = null } }
    fun unlockAdmin(pin: String): Boolean {
        val ok = pin == prefs.getString("admin_pin", null)
        adminUnlocked = ok || !adminLockEnabled
        adminLockError = if (ok || !adminLockEnabled) null else "Wrong admin PIN"
        return ok
    }

    fun setBackupLocation(uri: Uri, persist: Boolean = false) {
        if (persist) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        backupUri = uri.toString(); backupError = null; prefsSave()
    }
    fun clearBackupLocation() {
        autoBackupJob?.cancel(); autoBackupJob = null
        backupUri = null; backupAuto = false; backupError = null; prefsSave()
    }
    fun backupLocationLabel(): String {
        val u = backupUri ?: return "No backup file selected"
        return runCatching { Uri.parse(u).lastPathSegment?.substringAfterLast('/') ?: "Selected file" }.getOrDefault("Selected file")
    }
    fun backupLocationAccessible(): Boolean {
        val u = backupUri ?: return false
        return backupLocationAccessible(Uri.parse(u))
    }
    fun setAutoBackup(enabled: Boolean) {
        backupAuto = enabled && backupUri != null
        backupError = when {
            enabled && backupUri == null -> "Select a backup file first."
            enabled && backupUri != null && !backupLocationAccessible() -> "Backup file permission lost. Reselect file."
            else -> null
        }
        prefsSave()
        if (backupAuto) scheduleAutoBackup(immediate = true) else { autoBackupJob?.cancel(); autoBackupJob = null }
    }

    fun scheduleAutoBackup(immediate: Boolean = false) {
        if (!backupAuto || restoring) return
        val uri = backupUri ?: return
        val pass = backupPassword() // null => local-key encrypted mode
        autoBackupJob?.cancel()
        autoBackupJob = viewModelScope.launch(io) {
            if (!immediate) delay(2000)
            val result = runCatching { writeBackupToUri(Uri.parse(uri), pass) }
            withContext(Dispatchers.Main) {
                result.onSuccess {
                    backupLast = System.currentTimeMillis(); backupError = null; prefsSave()
                }.onFailure {
                    backupError = it.message ?: "Auto backup failed"; prefsSave()
                }
            }
        }
    }

    fun maybeRunDailyAutoBackup() {
        if (!backupAuto || restoring) return
        val uri = backupUri ?: return
        if (!backupLocationAccessible(Uri.parse(uri))) return
        val now = System.currentTimeMillis()
        val last = backupLast
        val due = last <= 0L || (now - last) >= 24L * 60L * 60L * 1000L
        if (due) scheduleAutoBackup(immediate = true)
    }

    suspend fun backupNow(uri: Uri? = backupUri?.let { Uri.parse(it) }, password: String? = backupPassword()): String = withContext(io) {
        val target = uri ?: return@withContext "Select backup file first"
        if (!backupLocationAccessible(target)) {
            val msg = "Backup file permission lost. Reselect file."
            withContext(Dispatchers.Main) { backupError = msg; prefsSave() }
            return@withContext msg
        }
        val pass = password?.takeIf { it.isNotBlank() } ?: backupPassword() // null => local encrypted backup
        runCatching {
            writeBackupToUri(target, pass)
            withContext(Dispatchers.Main) { backupLast = System.currentTimeMillis(); backupError = null; prefsSave() }
            "Backup saved"
        }.getOrElse { e ->
            val msg = "Backup failed: ${e.message ?: "unknown error"}"
            withContext(Dispatchers.Main) { backupError = msg; prefsSave() }
            msg
        }
    }

    private fun backupLocationAccessible(uri: Uri): Boolean {
        return runCatching { ctx.contentResolver.openInputStream(uri)?.close(); true }.getOrDefault(false)
    }

    private suspend fun writeBackupToUri(uri: Uri, password: String?) {
        val data = exportBackupEncrypted(password)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { os ->
            os.write(data.toByteArray(Charsets.UTF_8)); os.flush()
        } ?: ctx.contentResolver.openOutputStream(uri)?.use { os ->
            os.write(data.toByteArray(Charsets.UTF_8)); os.flush()
        } ?: error("Cannot open backup file")
        // Quick verification: ensure file is readable and decryptable with same key mode.
        val written = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Backup written but cannot be read back")
        previewBackupText(written, password).getOrElse { throw IllegalStateException(it.message ?: "Backup verification failed") }
    }

    data class BackupPreview(val createdAt: String, val appVersion: String, val wards: Int, val handovers: Int, val logs: Int, val cycles: Int, val templates: Int, val encrypted: String = "yes")

    private fun previewBackupText(text: String, password: String?): Result<BackupPreview> = runCatching {
        val bytes = Base64.decode(text.trim(), Base64.NO_WRAP)
        if (bytes.size < 6 + 1 + 16 + 12 + 16) error("Invalid backup file")
        val header = bytes.copyOfRange(0, 6).toString(Charsets.UTF_8)
        if (header != "BATON1") error("Invalid backup format")
        val mode = bytes[6].toInt()
        if (mode != 1 && mode != 2) error("Unsupported backup version")
        val salt = bytes.copyOfRange(7, 23)
        val iv = bytes.copyOfRange(23, 35)
        val ct = bytes.copyOfRange(35, bytes.size)
        val pass = password?.takeIf { it.isNotBlank() }
        if (mode == 1 && pass == null) error("Password required for this backup")
        val key = backupKey(pass, salt, mode)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ct)
        val file = json.decodeFromString(BackupFile.serializer(), plain.toString(Charsets.UTF_8))
        val created = file.meta["createdAt"] ?: file.meta["exportedAt"] ?: "unknown"
        BackupPreview(created, file.meta["appVersion"] ?: "unknown", file.wards.size, file.handovers.size, file.log.size, file.cycles.size, file.templates.size, if (mode == 2) "local-device key" else "password")
    }

    suspend fun previewBackup(uri: Uri, password: String?): BackupPreview = withContext(io) {
        val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read backup file")
        previewBackupText(text, password).getOrElse { throw it }
    }

    suspend fun restoreBackupFromUri(uri: Uri, password: String?): String = withContext(io) {
        runCatching {
            restoring = true
            val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read backup file")
            val msg = importBackupEncrypted(text, password)
            withContext(Dispatchers.Main) {
                if (!msg.startsWith("Restore failed") && !msg.startsWith("Invalid") && !msg.startsWith("Unsupported") && !msg.startsWith("Password required")) {
                    backupError = null; prefsSave()
                } else {
                    backupError = msg; prefsSave()
                }
            }
            msg
        }.getOrElse { e -> val msg = "Restore failed: ${e.message ?: "unknown error"}"; withContext(Dispatchers.Main) { backupError = msg; prefsSave() }; msg }.also { restoring = false }
    }

    // ---- export ----
    private fun stamp(ts: Long, p: String = "yyyy-MM-dd HH:mm:ss") = SimpleDateFormat(p, Locale.US).format(Date(ts))
    fun reportCsv(items: List<Handover>): String = buildString {
        appendLine("ward,date,shift,bed,patient,acuity,archived,severity,status,givenBy,receivedBy,readBack,sbarScore,openTasks,version,scores,vitals")
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        items.sortedWith(compareBy<Handover>({ it.date }, { it.ward }, { it.shift.ordinal }, { it.bed })).forEach { h ->
            val sc = h.scores.joinToString(" | ") { "${it.label}=${it.value}${if (it.detail.isNotBlank()) " (${it.detail})" else ""}" }
            val vt = h.vitals.joinToString(" | ") { v -> "${stamp(v.at)} T=${v.temp} HR=${v.hr} RR=${v.rr} BP=${v.bp} SpO2=${v.spo2}${if (v.note.isNotBlank()) " (${v.note})" else ""}" }
            appendLine(listOf(q(wardLabel(h.ward)), q(h.date), q(h.shift.label), q(h.bed), q(h.patient), q(h.effectiveAcuity.name), h.archived.toString(), q(h.sev.name), q(h.status.name), q(h.givenBy), q(h.receivedBy), h.readBack.toString(), h.score.toString(), h.openTasks.toString(), h.version.toString(), q(sc), q(vt)).joinToString(","))
        }
    }
    fun logCsv(): String = buildString {
        appendLine("time,text,hash")
        log.value.forEach { e -> appendLine("\"${stamp(e.ts)}\",\"${e.text.replace("\"", "\"\"")}\",\"${e.hash}\"") }
    }

    fun cycleItems(c: QipCycle): List<Handover> {
        val start = runCatching { LocalDate.parse(c.startDate) }.getOrNull() ?: LocalDate.MIN
        val end = runCatching { LocalDate.parse(c.endDate) }.getOrNull() ?: LocalDate.MAX
        return all.value.filter { h ->
            val d = runCatching { LocalDate.parse(h.date) }.getOrNull() ?: return@filter false
            !d.isBefore(start) && !d.isAfter(end) && (c.wardId.isBlank() || h.ward == c.wardId)
        }
    }
    private fun avgScore(items: List<Handover>) = if (items.isEmpty()) 0f else items.sumOf { it.score } / items.size.toFloat()
    private fun ackPct(items: List<Handover>): Int { val given = items.count { it.status != Status.DRAFT }.coerceAtLeast(1); val rcv = items.count { it.status == Status.RECEIVED }; return 100 * rcv / given }
    private fun readBackPct(items: List<Handover>): Int { val rcv = items.filter { it.status == Status.RECEIVED }; return 100 * rcv.count { it.readBack } / rcv.size.coerceAtLeast(1) }

    fun reportText(items: List<Handover>, label: String, cycle: QipCycle? = null): String = buildString {
        val n = items.size.coerceAtLeast(1)
        fun avg(f: (Handover) -> Int) = items.sumOf { f(it) } / n.toFloat()
        appendLine("Baton QIP-SBAR report · $label")
        appendLine("Generated: ${stamp(System.currentTimeMillis(), "yyyy-MM-dd HH:mm")} by $meLabel")
        if (cycle != null) {
            appendLine("Cycle: ${cycle.title}")
            appendLine("Period: ${cycle.startDate} to ${cycle.endDate} (${cycle.status})")
            appendLine("Ward scope: ${if (cycle.wardId.isBlank()) "All wards" else wardLabel(cycle.wardId)}")
            appendLine("Prepared by: ${cycle.preparedBy.ifBlank { meLabel }}")
            appendLine("Participating members: ${cycle.participants.ifBlank { "-" }}")
            appendLine("Head/In-charge: ${cycle.head.ifBlank { "-" }}")
            appendLine("Under supervision of: ${cycle.supervisor.ifBlank { "-" }}")
        }
        appendLine()
        appendLine("Handovers: ${items.size} (active ${items.count { !it.archived }}, archived/discharged ${items.count { it.archived }})")
        val withScores = items.count { it.scores.isNotEmpty() }
        val withVitals = items.count { it.vitals.isNotEmpty() }
        appendLine("With clinical scores: $withScores")
        appendLine("With vitals/obs entries: $withVitals")
        appendLine("Avg completeness: %.1f / 8".format(items.sumOf { it.score } / n.toFloat()))
        appendLine("  Situation: %.2f/2".format(avg { sec(it.sbar.s) })); appendLine("  Background: %.2f/2".format(avg { sec(it.sbar.b) }))
        appendLine("  Assessment: %.2f/2".format(avg { sec(it.sbar.a) })); appendLine("  Recommendation: %.2f/2".format(avg { sec(it.sbar.r, true) }))
        val given = items.count { it.status != Status.DRAFT }.coerceAtLeast(1); val rcv = items.filter { it.status == Status.RECEIVED }
        appendLine("Acknowledged: ${rcv.size}/$given (${100 * rcv.size / given}%)")
        appendLine("Read-back: ${rcv.count { it.readBack }}/${rcv.size.coerceAtLeast(1)} (${100 * rcv.count { it.readBack } / rcv.size.coerceAtLeast(1)}%)"); appendLine()

        if (cycle != null) {
            val start = runCatching { LocalDate.parse(cycle.startDate) }.getOrNull()
            val end = runCatching { LocalDate.parse(cycle.endDate) }.getOrNull()
            if (start != null && end != null) {
                val days = java.time.temporal.ChronoUnit.DAYS.between(start, end).toInt().coerceAtLeast(0)
                val baseEnd = start.plusDays((days / 2).toLong())
                val baseline = items.filter { (runCatching { LocalDate.parse(it.date) }.getOrNull() ?: end).let { d -> !d.isAfter(baseEnd) } }
                val endline = items.filter { (runCatching { LocalDate.parse(it.date) }.getOrNull() ?: start).let { d -> d.isAfter(baseEnd) } }
                appendLine("Baseline vs endline")
                appendLine("  Baseline (${start} to $baseEnd): ${baseline.size} handovers, avg %.1f/8, ack ${ackPct(baseline)}%, read-back ${readBackPct(baseline)}%".format(avgScore(baseline)))
                appendLine("  Endline (${baseEnd.plusDays(1)} to $end): ${endline.size} handovers, avg %.1f/8, ack ${ackPct(endline)}%, read-back ${readBackPct(endline)}%".format(avgScore(endline)))
                val delta = avgScore(endline) - avgScore(baseline)
                appendLine("  Change in avg completeness: ${if (delta >= 0) "+" else ""}%.2f".format(delta))
                appendLine()
            }
        }

        Shift.values().forEach { s -> val l = items.filter { it.shift == s }; if (l.isNotEmpty()) appendLine("${s.label}: %.1f/8 over ${l.size} handovers".format(l.sumOf { it.score } / l.size.toFloat())) }
        appendLine()
        val weakest = listOf("Situation" to avg { sec(it.sbar.s) }, "Background" to avg { sec(it.sbar.b) }, "Assessment" to avg { sec(it.sbar.a) }, "Recommendation" to avg { sec(it.sbar.r, true) }).minByOrNull { it.second }?.first ?: "Situation"
        appendLine("Weakest section: $weakest")
        appendLine("Suggested actions:")
        val acts = (cycle?.actions?.lines()?.filter { it.isNotBlank() } ?: emptyList()).ifEmpty {
            listOf("Standardize $weakest prompts during handover.", "Use read-back confirmation for unstable/watch patients.", "Review missed tasks and incomplete SBAR fields weekly.")
        }
        acts.forEach { appendLine("- $it") }
        if (cycle != null && cycle.notes.isNotBlank()) { appendLine(); appendLine("Notes: ${cycle.notes}") }
        appendLine(); appendLine("Audit appendix (recent):")
        log.value.takeLast(60).forEach { e -> appendLine("[${stamp(e.ts)}] ${e.text} #${e.hash}") }
    }

    fun handoverSheetText(items: List<Handover>, label: String): String = buildString {
        appendLine("Baton handover sheet · $label")
        appendLine("Generated: ${stamp(System.currentTimeMillis(), "yyyy-MM-dd HH:mm")} by $meLabel")
        appendLine()
        items.sortedWith(compareBy<Handover>({ it.ward }, { it.bed.toIntOrNull() ?: Int.MAX_VALUE }, { it.bed }, { it.shift.ordinal })).forEach { h ->
            appendLine("=== Bed ${h.bed} · ${h.patient.ifBlank { "Unnamed" }} · ${wardLabel(h.ward)} · ${h.shift.label} ===")
            appendLine("Status: ${h.status.name.lowercase()} | Acuity: ${h.effectiveAcuity.name} | Triage: ${h.triage ?: "-"} | Archived: ${if (h.archived) "yes" else "no"}")
            appendLine("S: ${h.sbar.s.ifBlank { "-" }}")
            appendLine("B: ${h.sbar.b.ifBlank { "-" }}")
            appendLine("A: ${h.sbar.a.ifBlank { "-" }}")
            appendLine("R: ${h.sbar.r.ifBlank { "-" }}")
            if (h.tasks.isNotEmpty()) appendLine("Tasks: " + h.tasks.joinToString("; ") { (if (it.done) "[x] " else "[ ] ") + it.text })
            if (h.scores.isNotEmpty()) appendLine("Scores: " + h.scores.joinToString("; ") { "${it.label}=${it.value}${if (it.detail.isNotBlank()) " (${it.detail})" else ""}" })
            if (h.vitals.isNotEmpty()) appendLine("Vitals: " + h.vitals.joinToString("; ") { v -> "${stamp(v.at)} T ${v.temp} HR ${v.hr} RR ${v.rr} BP ${v.bp} SpO2 ${v.spo2}${if (v.note.isNotBlank()) " (${v.note})" else ""}" })
            appendLine()
        }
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
        return if (parts.size == total) (0 until total).mapNotNull { parts[it] }.joinToString("") else null
    }
    fun reset() { parts.clear(); total = 0 }
    fun progress(): Pair<Int, Int> = parts.size to total
}
