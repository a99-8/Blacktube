package com.blacktube.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "tracks", indices = [Index("videoId")])
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
    /** file path or content:// document uri */
    val uri: String,
    /** "mp3" or "mp4" */
    val format: String,
    val addedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val hideThumbnail: Boolean = false,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "queue_music") val icon: String = "queue_music",
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
)

@Entity(
    tableName = "playlist_entries",
    foreignKeys = [
        ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("playlistId"), Index("trackId")],
)
data class PlaylistEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
)

/** Single-row table (id = 0) holding the last playback session. */
@Entity(tableName = "playback_state")
data class PlaybackStateEntity(
    @PrimaryKey val id: Int = 0,
    /** comma separated track ids in queue order */
    val queue: String,
    val index: Int,
    val positionMs: Long,
    val repeatMode: Int,
    val shuffle: Boolean,
)

/** Where the user stopped listening to a track; only present while the track is partly played. */
@Entity(
    tableName = "track_positions",
    foreignKeys = [ForeignKey(TrackEntity::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
data class TrackPositionEntity(
    @PrimaryKey val trackId: Long,
    val positionMs: Long,
)

data class EntryWithTrack(
    @Embedded val entry: PlaylistEntryEntity,
    @Relation(parentColumn = "trackId", entityColumn = "id") val track: TrackEntity,
)

data class PlaylistSummary(val id: Long, val name: String, val trackCount: Int, val icon: String, val totalDurationMs: Long = 0)
