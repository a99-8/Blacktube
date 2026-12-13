package com.blacktube.app.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.blacktube.app.data.TrackEntity

fun TrackEntity.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(if (uri.startsWith("/")) Uri.fromFile(java.io.File(uri)) else Uri.parse(uri))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(thumbnailUrl?.takeUnless { hideThumbnail }?.let(Uri::parse))
            .build()
    )
    .build()
