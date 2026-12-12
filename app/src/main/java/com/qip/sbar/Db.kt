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
    val vitals: String = "[]", val acuity: String? = null, val archived: Int = 0, val archivedAt: Long? = null,
    val givenBy: String?, val givenAt: Long?, val receivedBy: String?, val readBack: Boolean,
    val version: Int, val status: String, val triage: Int?,
    val updatedAt: Long = 0L, val updatedBy: String = ""
)
@Entity(tableName = "log") data class LogRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val ts: Long, val text: String, val hash: String)
/** Tombstones for sync delete propagation. */
@Entity(tableName = "tombstones")
data class TombstoneRow(@PrimaryKey val key: String, val entityId: String, val type: String, val deletedAt: Long, val by: String = "")
@Entity(tableName = "wards") data class WardRow(@PrimaryKey val id: String, val name: String, val type: String)
@Entity(tableName = "profile") data class ProfileRow(@PrimaryKey val id: Int = 1, val name: String, val role: String, val shift: String)
/** Received-but-not-yet-acknowledged handovers and unresolved conflicts survive an app restart. */
@Entity(tableName = "pending") data class PendingRow(@PrimaryKey val pkey: String, val kind: String, val json: String)
@Entity(tableName = "cycles")
data class CycleRow(
    @PrimaryKey val id: String, val title: String, val wardId: String, val startDate: String, val endDate: String,
    val status: String, val preparedBy: String, val participants: String, val head: String, val supervisor: String,
    val notes: String, val actions: String, val createdAt: Long, val updatedAt: Long = 0L
)
@Entity(tableName = "templates")
data class TemplateRow(
    @PrimaryKey val id: String, val name: String, val wardType: String, val role: String, val items: String, val updatedAt: Long = 0L
)

@Dao interface BatonDao {
    @Query("SELECT * FROM handovers WHERE date = :d") fun observeDay(d: String): Flow<List<HandoverRow>>
    @Query("SELECT * FROM handovers") fun observeAll(): Flow<List<HandoverRow>>
    @Query("SELECT * FROM handovers") suspend fun allHandoversNow(): List<HandoverRow>
    @Query("SELECT * FROM log ORDER BY id") fun observeLog(): Flow<List<LogRow>>
    @Query("SELECT * FROM log ORDER BY id") suspend fun logNow(): List<LogRow>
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

    @Query("SELECT * FROM cycles ORDER BY createdAt DESC") fun observeCycles(): Flow<List<CycleRow>>
    @Query("SELECT * FROM cycles") suspend fun cyclesNow(): List<CycleRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCycle(c: CycleRow)
    @Query("DELETE FROM cycles WHERE id = :id") suspend fun deleteCycle(id: String)
    @Query("DELETE FROM cycles") suspend fun clearCycles()

    @Query("SELECT * FROM templates ORDER BY name") fun observeTemplates(): Flow<List<TemplateRow>>
    @Query("SELECT * FROM templates") suspend fun templatesNow(): List<TemplateRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTemplate(t: TemplateRow)
    @Query("DELETE FROM templates WHERE id = :id") suspend fun deleteTemplate(id: String)
    @Query("DELETE FROM templates") suspend fun clearTemplates()

    @Query("SELECT * FROM tombstones") suspend fun tombstonesNow(): List<TombstoneRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTombstone(t: TombstoneRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTombstones(t: List<TombstoneRow>)
    @Query("DELETE FROM tombstones") suspend fun clearTombstones()
}

@Database(entities = [HandoverRow::class, LogRow::class, WardRow::class, ProfileRow::class, PendingRow::class, CycleRow::class, TemplateRow::class, TombstoneRow::class], version = 4, exportSchema = false)
abstract class BatonDb : RoomDatabase() {
    abstract fun dao(): BatonDao
    companion object {
        @Volatile private var inst: BatonDb? = null
        private val M2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE handovers ADD COLUMN vitals TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE handovers ADD COLUMN acuity TEXT")
                db.execSQL("ALTER TABLE handovers ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE handovers ADD COLUMN archivedAt INTEGER")
                db.execSQL("""CREATE TABLE IF NOT EXISTS cycles (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, wardId TEXT NOT NULL, startDate TEXT NOT NULL, endDate TEXT NOT NULL, status TEXT NOT NULL, preparedBy TEXT NOT NULL, participants TEXT NOT NULL, head TEXT NOT NULL, supervisor TEXT NOT NULL, notes TEXT NOT NULL, actions TEXT NOT NULL, createdAt INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS templates (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, wardType TEXT NOT NULL, role TEXT NOT NULL, items TEXT NOT NULL)""")
            }
        }
        private val M3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE handovers ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE handovers ADD COLUMN updatedBy TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE cycles ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE templates ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""CREATE TABLE IF NOT EXISTS tombstones (`key` TEXT NOT NULL PRIMARY KEY, entityId TEXT NOT NULL, type TEXT NOT NULL, deletedAt INTEGER NOT NULL, `by` TEXT NOT NULL DEFAULT '')""")
            }
        }
        fun get(c: Context): BatonDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, BatonDb::class.java, "baton.db")
                .addMigrations(M2_3, M3_4)
                .fallbackToDestructiveMigration()
                .build().also { inst = it }
        }
    }
}

private val rowJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val taskSer = ListSerializer(Task.serializer())
private val scoreSer = ListSerializer(ScoreEntry.serializer())
private val vitalSer = ListSerializer(VitalEntry.serializer())
private val strSer = ListSerializer(kotlinx.serialization.serializer<String>())

fun Handover.toRow() = HandoverRow(
    id, date, shift.name, ward, bed, patient, sev.name, sbar.s, sbar.b, sbar.a, sbar.r,
    rowJson.encodeToString(taskSer, tasks), rowJson.encodeToString(scoreSer, scores),
    rowJson.encodeToString(vitalSer, vitals), acuity?.name, if (archived) 1 else 0, archivedAt,
    givenBy, givenAt, receivedBy, readBack, version, status.name, triage, updatedAt, updatedBy
)
fun HandoverRow.toModel() = Handover(
    date, runCatching { Shift.valueOf(shift) }.getOrDefault(Shift.DAY), ward, bed, patient,
    runCatching { Sev.valueOf(sev) }.getOrDefault(Sev.STABLE), Sbar(s, b, a, r),
    runCatching { rowJson.decodeFromString(taskSer, tasks) }.getOrDefault(emptyList()),
    runCatching { rowJson.decodeFromString(scoreSer, scores) }.getOrDefault(emptyList()),
    runCatching { rowJson.decodeFromString(vitalSer, vitals) }.getOrDefault(emptyList()),
    acuity?.let { runCatching { Acuity.valueOf(it) }.getOrNull() },
    archived == 1, archivedAt,
    givenBy, givenAt, receivedBy, readBack, version, runCatching { Status.valueOf(status) }.getOrDefault(Status.DRAFT), triage,
    updatedAt, updatedBy
)

fun QipCycle.toRow() = CycleRow(id, title, wardId, startDate, endDate, status, preparedBy, participants, head, supervisor, notes, actions, createdAt, updatedAt)
fun CycleRow.toModel() = QipCycle(id, title, wardId, startDate, endDate, status, preparedBy, participants, head, supervisor, notes, actions, createdAt, updatedAt)

fun ChecklistTemplate.toRow() = TemplateRow(id, name, wardId, role, rowJson.encodeToString(strSer, tasks), updatedAt)
fun TemplateRow.toModel() = ChecklistTemplate(id, name, wardType, role, runCatching { rowJson.decodeFromString(strSer, items) }.getOrDefault(emptyList()), updatedAt)

fun Tombstone.toRow() = TombstoneRow("$type|$id", id, type, deletedAt, by)
fun TombstoneRow.toModel() = Tombstone(entityId, type, deletedAt, by)
