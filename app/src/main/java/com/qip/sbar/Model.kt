package com.qip.sbar

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

@Serializable enum class Shift(val label: String, val range: String) { DAY("Day", "08–14"), EVENING("Evening", "14–20"), NIGHT("Night", "20–08") }
@Serializable enum class Sev { UNSTABLE, WATCH, STABLE }
@Serializable enum class Status { DRAFT, GIVEN, RECEIVED }

/** type: "ER", "IPD", "ICU", "OR" or "Other". Every handover belongs to exactly one ward. */
@Serializable data class Ward(val id: String, val name: String, val type: String)

@Serializable data class Task(val id: String = UUID.randomUUID().toString(), val text: String, val done: Boolean = false, val from: Shift? = null)
@Serializable data class Sbar(val s: String = "", val b: String = "", val a: String = "", val r: String = "")

/** Timestamped vitals/observation entry. */
@Serializable data class VitalEntry(
    val id: String = UUID.randomUUID().toString(),
    val temp: String = "",
    val hr: String = "",
    val rr: String = "",
    val bp: String = "",
    val spo2: String = "",
    val note: String = "",
    val at: Long = System.currentTimeMillis()
)

@Serializable enum class Acuity { STABLE, WATCH, CRITICAL }

/** Clinical scoring (e.g. NEWS2/MEWS/GCS/Pain) recorded per handover. */
@Serializable data class ScoreEntry(
    val id: String = UUID.randomUUID().toString(),
    val type: String,
    val label: String,
    val value: String,
    val detail: String = "",
    val at: Long = System.currentTimeMillis()
)

/** shift = the shift this person works (asked in the profile). */
@Serializable data class Profile(val name: String = "", val role: String = "Doctor", val shift: Shift = Shift.DAY)

@Serializable data class LogEntry(val ts: Long, val text: String, val hash: String)

/** QIP improvement cycle for report period selection and team metadata. */
@Serializable data class QipCycle(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "QIP cycle",
    val wardId: String = "", // empty = all wards
    val startDate: String = LocalDate.now().toString(),
    val endDate: String = LocalDate.now().plusDays(29).toString(),
    val status: String = "active", // active|completed
    val preparedBy: String = "",
    val participants: String = "",
    val head: String = "",
    val supervisor: String = "",
    val notes: String = "",
    val actions: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** Per-ward/role shift checklist template. */
@Serializable data class ChecklistTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val wardType: String = "Any", // Any/ER/IPD/ICU/OR/Other
    val role: String = "Any",
    val items: List<String> = emptyList()
)

/** One patient, one shift, one day. id = ward|date|shift|bed. `date` is the date the shift STARTED (Night 20:00-08:00 belongs to the evening it began). */
@Serializable data class Handover(
    val date: String, val shift: Shift, val ward: String, val bed: String, val patient: String,
    val sev: Sev = Sev.STABLE, val sbar: Sbar = Sbar(), val tasks: List<Task> = emptyList(),
    val scores: List<ScoreEntry> = emptyList(),
    val vitals: List<VitalEntry> = emptyList(),
    val acuity: Acuity? = null,
    val archived: Boolean = false,
    val archivedAt: Long? = null,
    val givenBy: String? = null, val givenAt: Long? = null, val receivedBy: String? = null,
    val readBack: Boolean = false, val version: Int = 1, val status: Status = Status.DRAFT, val triage: Int? = null
) {
    val id: String get() = "$ward|$date|${shift.name}|$bed"
    val effectiveAcuity get() = acuity ?: when (sev) { Sev.UNSTABLE -> Acuity.CRITICAL; Sev.WATCH -> Acuity.WATCH; Sev.STABLE -> Acuity.STABLE }
}

object Shifts {
    fun current(t: LocalDateTime = LocalDateTime.now()): Shift = when (t.hour) { in 8..13 -> Shift.DAY; in 14..19 -> Shift.EVENING; else -> Shift.NIGHT }
    /** Night shift after midnight still belongs to the previous day. */
    fun date(t: LocalDateTime = LocalDateTime.now()): LocalDate = if (t.hour < 8) t.toLocalDate().minusDays(1) else t.toLocalDate()
}

object ScoreCatalog {
    data class Spec(val type: String, val label: String, val hint: String)
    val presets = listOf(
        Spec("NEWS2", "NEWS2 (quick)", "e.g. 3 or 0–20"),
        Spec("MEWS", "MEWS", "e.g. 2"),
        Spec("GCS", "GCS", "e.g. 15 (E4V5M6)"),
        Spec("PAIN", "Pain (NRS)", "0–10"),
        Spec("RASS", "RASS", "e.g. 0"),
        Spec("CUSTOM", "Custom score", "Name + value")
    )
}

/** QIP completeness: each of S/B/A/R scored 0-2 (R needs an if-then for 2). Max 8. */
fun sec(t: String, needIf: Boolean = false) = when {
    t.isBlank() -> 0
    t.length < 25 || (needIf && !t.contains("if", true)) -> 1
    else -> 2
}
val Handover.score: Int get() = sec(sbar.s) + sec(sbar.b) + sec(sbar.a) + sec(sbar.r, true)
val Handover.openTasks: Int get() = tasks.count { !it.done }

fun Handover.rNeedsIf() = sev != Sev.STABLE
fun Handover.canGive(): String? = when {
    bed.isBlank() -> "Bed is required"
    patient.isBlank() -> "Patient is required"
    sbar.s.isBlank() -> "Situation (S) is required before giving"
    rNeedsIf() && !sbar.r.contains("if", true) -> "Recommendation must include an if-then for unstable/watch patients"
    else -> null
}
