package com.kontur.market

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert

/**
 * 3.16: the last good answer of a screen's main read, kept on the phone — the app opens with it at once and can show
 * it without a network. One row per (server, person, request); the body is the server's JSON as it came.
 */
@Entity(tableName = "snapshots")
internal data class SnapshotRow(@PrimaryKey val key: String, val body: String, val savedAt: Long)

@Dao
internal interface SnapshotDao {
    @Query("SELECT * FROM snapshots WHERE `key` = :key")
    suspend fun get(key: String): SnapshotRow?

    @Upsert
    suspend fun put(row: SnapshotRow)

    @Query("DELETE FROM snapshots")
    suspend fun clear()

    @Query("DELETE FROM snapshots WHERE savedAt < :before")
    suspend fun prune(before: Long)
}

// 3.17: version 2 adds the money actions on the way; the copies are a cache, so an older file is simply rebuilt
@Database(entities = [SnapshotRow::class, PendingMoney::class], version = 2, exportSchema = false)
internal abstract class NebulaDb : RoomDatabase() {
    abstract fun snapshots(): SnapshotDao
    abstract fun pending(): PendingMoneyDao

    companion object {
        @Volatile
        private var one: NebulaDb? = null

        fun of(context: Context): NebulaDb = one ?: synchronized(this) {
            one ?: Room.databaseBuilder(context.applicationContext, NebulaDb::class.java, "nebula-data.db")
                .fallbackToDestructiveMigration(true)
                .build().also { one = it }
        }
    }
}

internal class RoomPendingJournal(context: Context) : PendingJournal {
    private val db by lazy { NebulaDb.of(context) }
    override suspend fun put(row: PendingMoney) = db.pending().put(row)
    override suspend fun remove(id: String) = db.pending().remove(id)
    override suspend fun of(owner: String) = db.pending().of(owner)
    override suspend fun clear() = db.pending().clear()
}

internal class Snapshot(val body: String, val savedAt: Long)

/** Where snapshots live; a test gives a map in memory instead of the database. */
internal interface SnapshotStore {
    suspend fun read(key: String): Snapshot?
    suspend fun write(key: String, body: String, savedAt: Long)
    suspend fun clear()
}

internal class MemorySnapshotStore : SnapshotStore {
    private val rows = java.util.concurrent.ConcurrentHashMap<String, Snapshot>()
    override suspend fun read(key: String) = rows[key]
    override suspend fun write(key: String, body: String, savedAt: Long) { rows[key] = Snapshot(body, savedAt) }
    override suspend fun clear() = rows.clear()
}

internal class RoomSnapshotStore(context: Context) : SnapshotStore {
    private val db by lazy { NebulaDb.of(context) }
    private var pruned = false

    override suspend fun read(key: String): Snapshot? = runCatching { db.snapshots().get(key) }.getOrNull()?.let { Snapshot(it.body, it.savedAt) }

    override suspend fun write(key: String, body: String, savedAt: Long) {
        runCatching {
            db.snapshots().put(SnapshotRow(key, body, savedAt))
            // once a run: what was not refreshed for a month is no longer worth showing
            if (!pruned) { pruned = true; db.snapshots().prune(savedAt - 30L * 24 * 3600 * 1000) }
        }
    }

    override suspend fun clear() { runCatching { db.snapshots().clear() } }
}
