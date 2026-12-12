package com.qip.sbar

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Everything is stored in Room, forever. The UI only ever *shows* one day at a time (see QipVm.day). */
@Entity(tableName = "handovers", indices = [Index("date"), Index("ward")])
data class HandoverRow(
    @PrimaryKey val id: String, val date: String, val shift: String, val ward: String, val bed: String, val patient: String,
    val sev: String, val s: String, val b: String, val a: String, val r: String, val tasks: String, val scores: String = "[]",
    val givenBy: String?, val givenAt: Long?, val receivedBy: String?, val readBack: Boolean,
    val version: Int, val status: String, val triage: Int?
)
@Entity(tableName = "log") data class LogRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val ts: Long, val text: String, val hash: String)
@Entity(tableName = "wards") data class WardRow(@PrimaryKey val id: String, val name: String, val type: String)
@Entity(tableName = "profile") data class ProfileRow(@PrimaryKey val id: Int = 1, val name: String, val role: String, val shift: String)
/** Received-but-not-yet-acknowledged handovers and unresolved conflicts survive an app restart. */
@Entity(tableName = "pending") data class PendingRow(@PrimaryKey val pkey: String, val kind: String, val json: String)

@Dao interface BatonDao {
    @Query("SELECT * FROM handovers WHERE date = :d") fun observeDay(d: String): Flow<List<HandoverRow>>
    @Query("SELECT * FROM handovers") fun observeAll(): Flow<List<HandoverRow>>
    @Query("SELECT * FROM log ORDER BY id") fun observeLog(): Flow<List<LogRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(h: HandoverRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(h: List<HandoverRow>)
    @Query("DELETE FROM handovers WHERE id = :id") suspend fun deleteHandover(id: String)
    @Insert suspend fun addLog(e: LogRow)
    @Query("SELECT hash FROM log ORDER BY id DESC LIMIT 1") suspend fun lastHash(): String?
    @Query("SELECT * FROM wards ORDER BY name") suspend fun wards(): List<WardRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWard(w: WardRow)
    @Query("DELETE FROM wards WHERE id = :id") suspend fun deleteWard(id: String)
    @Query("SELECT * FROM profile WHERE id = 1") suspend fun profile(): ProfileRow?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProfile(p: ProfileRow)
    @Query("SELECT * FROM pending") suspend fun pending(): List<PendingRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPending(p: PendingRow)
    @Query("DELETE FROM pending") suspend fun clearPending()
    @Query("DELETE FROM handovers") suspend fun clearHandovers()
    @Query("DELETE FROM log") suspend fun clearLog()
    @Query("DELETE FROM wards") suspend fun clearWards()
}

@Database(entities = [HandoverRow::class, LogRow::class, WardRow::class, ProfileRow::class, PendingRow::class], version = 2, exportSchema = false)
abstract class BatonDb : RoomDatabase() {
    abstract fun dao(): BatonDao
    companion object {
        @Volatile private var inst: BatonDb? = null
        fun get(c: Context): BatonDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, BatonDb::class.java, "baton.db")
                .fallbackToDestructiveMigration()
                .build().also { inst = it }
        }
    }
}

private val rowJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val taskSer = ListSerializer(Task.serializer())
private val scoreSer = ListSerializer(ScoreEntry.serializer())

fun Handover.toRow() = HandoverRow(
    id, date, shift.name, ward, bed, patient, sev.name, sbar.s, sbar.b, sbar.a, sbar.r,
    rowJson.encodeToString(taskSer, tasks), rowJson.encodeToString(scoreSer, scores), givenBy, givenAt, receivedBy, readBack, version, status.name, triage
)
fun HandoverRow.toModel() = Handover(
    date, runCatching { Shift.valueOf(shift) }.getOrDefault(Shift.DAY), ward, bed, patient,
    runCatching { Sev.valueOf(sev) }.getOrDefault(Sev.STABLE), Sbar(s, b, a, r),
    runCatching { rowJson.decodeFromString(taskSer, tasks) }.getOrDefault(emptyList()),
    runCatching { rowJson.decodeFromString(scoreSer, scores) }.getOrDefault(emptyList()),
    givenBy, givenAt, receivedBy, readBack, version, runCatching { Status.valueOf(status) }.getOrDefault(Status.DRAFT), triage
)
