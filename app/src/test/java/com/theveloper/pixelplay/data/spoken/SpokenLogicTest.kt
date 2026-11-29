package com.theveloper.pixelplay.data.spoken

import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsBookDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsChapter
import com.theveloper.pixelplay.data.audiobookshelf.AbsStreamProxy
import com.theveloper.pixelplay.data.audiobookshelf.AbsTrack
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.ConnectException
import java.io.IOException

class SpokenLogicTest {

    @Test
    fun `queue item ids round-trip and are recognised as spoken`() {
        val ref = SpokenRef("3f2a-uuid", "ep-1", 120_000L, 3_600_000L, "12345")
        val parsed = SpokenRef.parse(ref.encode())
        assertEquals(ref, parsed)
        assertTrue(SpokenRef.isSpoken(ref.encode()))
        assertFalse(SpokenRef.isSpoken("navidrome_abc"))
        assertNull(SpokenRef.parse("12345"))
    }

    @Test
    fun `a book without an episode keeps a null episode id`() {
        val ref = SpokenRef("item", null, 0L, 10L, "9")
        assertNull(SpokenRef.parse(ref.encode())!!.episodeId)
    }

    @Test
    fun `stream uri carries item and file`() {
        val uri = AbsStreamProxy.uriFor("item-1", "777")
        assertEquals("item-1" to "777", AbsStreamProxy.parse(uri))
        assertNull(AbsStreamProxy.parse("navidrome://x"))
    }

    @Test
    fun `a book position is found in the right file of a multi-file book`() {
        val detail = AbsBookDetail(
            book = AbsBook("b", "lib", "Book", "Author", "", emptyList(), 300.0, 0L, true),
            description = "",
            tracks = listOf(
                AbsTrack("1", 0.0, 100.0, null, "a.mp3", 0),
                AbsTrack("2", 100.0, 100.0, null, "b.mp3", 0),
                AbsTrack("3", 200.0, 100.0, null, "c.mp3", 0)
            ),
            chapters = emptyList()
        )
        val songs = SpokenMedia.bookSongs(detail, null, null)
        assertEquals(3, songs.size)
        val (song, offset) = SpokenMedia.locate(songs, 150_000L)!!
        assertEquals("2", SpokenRef.parse(song.id)!!.ino)
        assertEquals(50_000L, offset)
        assertEquals(300_000L, SpokenRef.parse(song.id)!!.totalMs)
    }

    @Test
    fun `chapter lookup picks the chapter that contains the position`() {
        val chapters = listOf(AbsChapter(0.0, 60.0, "One"), AbsChapter(60.0, 120.0, "Two"), AbsChapter(120.0, 180.0, "Three"))
        assertEquals(0, SpokenMedia.chapterAt(chapters, 10.0))
        assertEquals(1, SpokenMedia.chapterAt(chapters, 61.0))
        assertEquals(2, SpokenMedia.chapterAt(chapters, 500.0))
    }

    @Test
    fun `the backup address is used when the main one can't be reached, and remembered`() {
        val address = ServerAddress("https://main.ts.net:8443", "http://192.168.1.10:13378")
        val seen = mutableListOf<String>()
        val result = address.call { base ->
            seen += base
            if (base.contains("main")) throw ConnectException("down") else "ok"
        }
        assertEquals("ok", result)
        assertEquals(listOf("https://main.ts.net:8443", "http://192.168.1.10:13378"), seen)
        assertEquals("http://192.168.1.10:13378", address.current)
    }

    @Test
    fun `other errors are not retried on the backup address`() {
        val address = ServerAddress("https://main.ts.net", "http://192.168.1.10")
        var calls = 0
        assertThrows<IOException> {
            address.call<String> { calls++; throw IOException("HTTP 500") }
        }
        assertEquals(1, calls)
    }

    @Test
    fun `addresses without a scheme get https`() {
        assertEquals("https://host:8443", ServerAddress.normalize("host:8443/"))
    }
}
