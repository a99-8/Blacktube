package com.blacktube.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query("SELECT format FROM tracks WHERE videoId = :videoId")
    suspend fun formatsFor(videoId: String): List<String>

    @Query("SELECT * FROM tracks WHERE videoId = :videoId AND format = :format LIMIT 1")
    suspend fun find(videoId: String, format: String): TrackEntity?

    @Query("SELECT videoId FROM tracks WHERE format = :format")
    suspend fun videoIds(format: String): List<String>

    @Query("SELECT COUNT(*) FROM tracks WHERE addedAt >= :since")
    fun countAddedSince(since: Long): Flow<Int>

    @Insert
    suspend fun insert(track: TrackEntity): Long

    @Delete
    suspend fun delete(track: TrackEntity)

    @Query("UPDATE tracks SET title = :title, uri = :uri WHERE id = :id")
    suspend fun rename(id: Long, title: String, uri: String)

    @Query("UPDATE tracks SET hideThumbnail = :hide WHERE id IN (:ids)")
    suspend fun setHideThumbnail(ids: List<Long>, hide: Boolean)
}

@Dao
interface PlaylistDao {
    @Query(
        "SELECT p.id AS id, p.name AS name, p.icon AS icon, " +
            "(SELECT COUNT(*) FROM playlist_entries e WHERE e.playlistId = p.id) AS trackCount, " +
            "(SELECT COALESCE(SUM(t.durationMs), 0) FROM playlist_entries e JOIN tracks t ON t.id = e.trackId WHERE e.playlistId = p.id) AS totalDurationMs " +
            "FROM playlists p ORDER BY p.sortOrder, p.createdAt DESC"
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observePlaylist(id: Long): Flow<PlaylistEntity?>

    @Transaction
    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    fun observeEntries(playlistId: Long): Flow<List<EntryWithTrack>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("SELECT * FROM playlists WHERE name = :name ORDER BY id LIMIT 1")
    suspend fun findByName(name: String): PlaylistEntity?

    @Query("SELECT COUNT(*) FROM playlist_entries WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun countEntry(playlistId: Long, trackId: Long): Int

    @Query("UPDATE playlists SET name = :name, icon = :icon WHERE id = :id")
    suspend fun update(id: Long, name: String, icon: String)

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getPlaylist(id: Long): PlaylistEntity?

    @Transaction
    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    suspend fun entriesOnce(playlistId: Long): List<EntryWithTrack>

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE playlists SET sortOrder = :order WHERE id = :id")
    suspend fun setSortOrder(id: Long, order: Int)

    @Transaction
    suspend fun setSortOrders(ids: List<Long>) {
        ids.forEachIndexed { i, id -> setSortOrder(id, i) }
    }

    @Insert
    suspend fun insertEntry(entry: PlaylistEntryEntity): Long

    @Query("DELETE FROM playlist_entries WHERE id = :entryId")
    suspend fun deleteEntry(entryId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query("UPDATE playlist_entries SET position = :position WHERE id = :entryId")
    suspend fun setPosition(entryId: Long, position: Int)

    @Query("SELECT id FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    suspend fun entryIds(playlistId: Long): List<Long>

    @Transaction
    suspend fun reorder(orderedEntryIds: List<Long>) {
        orderedEntryIds.forEachIndexed { index, id -> setPosition(id, index) }
    }
}

@Dao
interface PlaybackStateDao {
    @Query("SELECT * FROM playback_state WHERE id = 0")
    suspend fun get(): PlaybackStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(state: PlaybackStateEntity)
}

@Dao
interface TrackPositionDao {
    @Query("SELECT * FROM track_positions")
    fun observeAll(): Flow<List<TrackPositionEntity>>

    @Query("SELECT positionMs FROM track_positions WHERE trackId = :trackId")
    suspend fun get(trackId: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(position: TrackPositionEntity)

    @Query("DELETE FROM track_positions WHERE trackId = :trackId")
    suspend fun clear(trackId: Long)

    @Query("DELETE FROM track_positions")
    suspend fun clearAll()
}

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistEntryEntity::class, PlaybackStateEntity::class, TrackPositionEntity::class],
    version = 5,
)
abstract class AppDatabase : RoomDatabase() {
    companion object {
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN hideThumbnail INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `track_positions` (`trackId` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, PRIMARY KEY(`trackId`), FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            }
        }
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN icon TEXT NOT NULL DEFAULT 'queue_music'")
            }
        }
    }

    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playbackStateDao(): PlaybackStateDao
    abstract fun trackPositionDao(): TrackPositionDao
}
