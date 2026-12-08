package com.qip.sbar

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable enum class Shift(val label: String, val range: String) { DAY("Day", "08–14"), EVENING("Evening", "14–20"), NIGHT("Night", "20–08") }
@Serializable enum class Sev { UNSTABLE, WATCH, STABLE }
@Serializable enum class Status { DRAFT, GIVEN, RECEIVED }

/** type: "ER", "IPD" or "ICU". Every handover belongs to exactly one ward. */
@Serializable data class Ward(val id: String, val name: String, val type: String)

@Serializable data class Task(val id: String = UUID.randomUUID().toString(), val text: String, val done: Boolean = false, val from: Shift? = null)
@Serializable data class Sbar(val s: String = "", val b: String = "", val a: String = "", val r: String = "")

@Serializable data class Profile(val name: String = "", val role: String = "Nurse")

/** One patient, one shift. id = ward|date|shift|bed, so every record is tied to a shift and a doctor. */
@Serializable data class Handover(
    val date: String, val shift: Shift, val ward: String, val bed: String, val patient: String,
    val sev: Sev = Sev.STABLE, val sbar: Sbar = Sbar(), val tasks: List<Task> = emptyList(),
    val givenBy: String? = null, val givenAt: Long? = null, val receivedBy: String? = null,
    val readBack: Boolean = false, val version: Int = 1, val status: Status = Status.DRAFT, val triage: Int? = null
) { val id: String get() = "$ward|$date|${shift.name}|$bed" }

/** QIP completeness: each of S/B/A/R scored 0-2 (R needs an if-then for 2). Max 8. */
fun sec(t: String, needIf: Boolean = false) = when {
    t.isBlank() -> 0
    t.length < 25 || (needIf && !t.contains("if", true)) -> 1
    else -> 2
}
val Handover.score: Int get() = sec(sbar.s) + sec(sbar.b) + sec(sbar.a) + sec(sbar.r, true)

fun Handover.rNeedsIf() = sev != Sev.STABLE
fun Handover.canGive(): String? = when {
    bed.isBlank() -> "Bed is required"
    patient.isBlank() -> "Patient is required"
    sbar.s.isBlank() -> "Situation (S) is required before giving"
    rNeedsIf() && !sbar.r.contains("if", true) -> "Recommendation must include an if-then for unstable/watch patients"
    else -> null
}
