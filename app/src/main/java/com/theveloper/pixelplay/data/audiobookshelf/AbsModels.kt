package com.theveloper.pixelplay.data.audiobookshelf

import androidx.compose.runtime.Immutable

@Immutable
data class AbsLibrary(
    val id: String,
    val name: String,
    val mediaType: String, // "book" or "podcast"
    val folders: List<AbsFolder>
) {
    val isPodcast: Boolean get() = mediaType == "podcast"
}

@Immutable
data class AbsFolder(val id: String, val fullPath: String)

/** An Audiobook as listed in a library. */
@Immutable
data class AbsBook(
    val itemId: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val narrator: String,
    val series: List<String>,
    val durationSec: Double,
    val addedAt: Long,
    val hasCover: Boolean
)

/** A Podcast (subscribed show) as listed in a library. */
@Immutable
data class AbsPodcast(
    val itemId: String,
    val libraryId: String,
    val title: String,
    val author: String,
    val feedUrl: String,
    val episodeCount: Int,
    val addedAt: Long,
    val hasCover: Boolean
)

@Immutable
data class AbsEpisode(
    val itemId: String,
    val episodeId: String,
    val title: String,
    val podcastTitle: String,
    val description: String,
    val publishedAt: Long,
    val durationSec: Double,
    val ino: String?
)

@Immutable
data class AbsChapter(val startSec: Double, val endSec: Double, val title: String)

/** One audio file of an Audiobook, placed on the book's timeline. */
@Immutable
data class AbsTrack(
    val ino: String,
    val startOffsetSec: Double,
    val durationSec: Double,
    val mimeType: String?,
    val fileName: String,
    val sizeBytes: Long
)

@Immutable
data class AbsBookDetail(
    val book: AbsBook,
    val description: String,
    val tracks: List<AbsTrack>,
    val chapters: List<AbsChapter>
)

@Immutable
data class AbsPodcastDetail(
    val podcast: AbsPodcast,
    val description: String,
    val episodes: List<AbsEpisode>
)

/** Listening progress of one Audiobook or Episode, as the server or the phone has it. */
@Immutable
data class AbsProgress(
    val itemId: String,
    val episodeId: String?,
    val currentTimeSec: Double,
    val durationSec: Double,
    val isFinished: Boolean,
    val lastUpdate: Long
) {
    val key: String get() = progressKey(itemId, episodeId)
    val fraction: Float
        get() = if (isFinished) 1f else if (durationSec > 0) (currentTimeSec / durationSec).toFloat().coerceIn(0f, 1f) else 0f
}

fun progressKey(itemId: String, episodeId: String?): String =
    if (episodeId.isNullOrBlank()) itemId else "$itemId/$episodeId"
