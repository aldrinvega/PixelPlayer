package com.theveloper.pixelplay.data.spoken

import com.theveloper.pixelplay.data.audiobookshelf.AbsBookDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsChapter
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.AbsStreamProxy
import com.theveloper.pixelplay.data.audiobookshelf.AbsTrack
import com.theveloper.pixelplay.data.model.Song

/**
 * Where a queue item sits inside an Audiobook or Episode. Encoded in the queue item's id so the
 * player service can report Listening progress without any other lookup:
 * `abs|itemId|episodeId|startOffsetMs|totalMs|ino`.
 */
data class SpokenRef(
    val itemId: String,
    val episodeId: String?,
    val startOffsetMs: Long,
    val totalMs: Long,
    val ino: String
) {
    fun encode(): String = listOf(PREFIX, itemId, episodeId.orEmpty(), startOffsetMs, totalMs, ino).joinToString("|")

    companion object {
        const val PREFIX = "abs"

        fun parse(id: String?): SpokenRef? {
            if (id == null || !id.startsWith("$PREFIX|")) return null
            val p = id.split('|')
            if (p.size < 6) return null
            return SpokenRef(
                itemId = p[1],
                episodeId = p[2].ifBlank { null },
                startOffsetMs = p[3].toLongOrNull() ?: 0L,
                totalMs = p[4].toLongOrNull() ?: 0L,
                ino = p[5]
            )
        }

        fun isSpoken(id: String?): Boolean = id?.startsWith("$PREFIX|") == true
    }
}

/** Builds queue items (Songs) for Audiobooks and Episodes. They never enter the music library. */
object SpokenMedia {

    fun bookSongs(detail: AbsBookDetail, coverUrl: String?, downloads: SpokenDownloads?): List<Song> {
        val book = detail.book
        val totalMs = (book.durationSec * 1000).toLong().takeIf { it > 0 }
            ?: (detail.tracks.sumOf { it.durationSec } * 1000).toLong()
        val multi = detail.tracks.size > 1
        return detail.tracks.mapIndexed { index, track ->
            val ref = SpokenRef(book.itemId, null, (track.startOffsetSec * 1000).toLong(), totalMs, track.ino)
            song(
                ref = ref,
                title = if (multi) "${book.title} · Part ${index + 1}" else book.title,
                artist = book.author.ifBlank { "Unknown author" },
                album = book.title,
                coverUrl = coverUrl,
                track = track,
                trackNumber = index + 1,
                local = downloads?.localFile(book.itemId, null, track.ino)?.absolutePath
            )
        }
    }

    fun episodeSong(episode: AbsEpisode, author: String, coverUrl: String?, downloads: SpokenDownloads?): Song? {
        val ino = episode.ino ?: return null
        val totalMs = (episode.durationSec * 1000).toLong()
        val ref = SpokenRef(episode.itemId, episode.episodeId, 0L, totalMs, ino)
        return song(
            ref = ref,
            title = episode.title,
            artist = episode.podcastTitle.ifBlank { author },
            album = episode.podcastTitle,
            coverUrl = coverUrl,
            track = AbsTrack(ino, 0.0, episode.durationSec, null, "", 0L),
            trackNumber = 1,
            local = downloads?.localFile(episode.itemId, episode.episodeId, ino)?.absolutePath
        )
    }

    private fun song(
        ref: SpokenRef,
        title: String,
        artist: String,
        album: String,
        coverUrl: String?,
        track: AbsTrack,
        trackNumber: Int,
        local: String?
    ): Song {
        val content = local ?: AbsStreamProxy.uriFor(ref.itemId, ref.ino)
        return Song(
            id = ref.encode(),
            title = title,
            artist = artist,
            artistId = -1L,
            album = album,
            albumId = SPOKEN_ALBUM_ID,
            albumArtist = artist,
            path = local ?: "",
            contentUriString = content,
            albumArtUriString = coverUrl,
            duration = (track.durationSec * 1000).toLong(),
            genre = null,
            trackNumber = trackNumber,
            mimeType = track.mimeType,
            bitrate = null,
            sampleRate = null
        )
    }

    /** The queue item and the position inside it for a point on the whole book's timeline. */
    fun locate(songs: List<Song>, globalMs: Long): Pair<Song, Long>? {
        if (songs.isEmpty()) return null
        val target = songs.lastOrNull { (SpokenRef.parse(it.id)?.startOffsetMs ?: 0L) <= globalMs } ?: songs.first()
        val offset = SpokenRef.parse(target.id)?.startOffsetMs ?: 0L
        return target to (globalMs - offset).coerceAtLeast(0L)
    }

    /** The chapter that contains [globalSec], if any. */
    fun chapterAt(chapters: List<AbsChapter>, globalSec: Double): Int =
        chapters.indexOfLast { it.startSec <= globalSec + 0.5 }.coerceAtLeast(0)

    /** Albums of spoken queue items share one id so nothing music-related matches them. */
    const val SPOKEN_ALBUM_ID = -7_700_000_000L
}
