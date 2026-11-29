package com.theveloper.pixelplay.data.spoken

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsBookDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsChapter
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.AbsTrack
import com.theveloper.pixelplay.data.audiobookshelf.AudiobookshelfRepository
import com.theveloper.pixelplay.data.audiobookshelf.progressKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadState { QUEUED, RUNNING, WAITING_FOR_WIFI, DONE, FAILED }

@Immutable
data class DownloadedFile(
    val ino: String,
    val startOffsetSec: Double,
    val durationSec: Double,
    val mimeType: String?,
    val fileName: String,
    val localPath: String,
    val downloadId: Long
)

/**
 * A Download: an Audiobook or Episode saved on the phone. It keeps everything needed to show
 * and play it offline.
 */
@Immutable
data class SpokenDownload(
    val itemId: String,
    val episodeId: String?,
    val title: String,
    val author: String,
    val podcastTitle: String,
    val durationSec: Double,
    val chapters: List<AbsChapter>,
    val files: List<DownloadedFile>,
    val addedAt: Long,
    val state: DownloadState = DownloadState.QUEUED,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0
) {
    val key: String get() = progressKey(itemId, episodeId)
    val isEpisode: Boolean get() = episodeId != null
    val fraction: Float get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f
}

/**
 * Downloads go through Android's DownloadManager, Wi-Fi only, into the app's own storage.
 * Nothing is removed automatically: a Download stays until it is removed by hand.
 */
@Singleton
class SpokenDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: AudiobookshelfRepository
) {
    private val prefs = context.getSharedPreferences("spoken_downloads", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(DownloadManager::class.java)

    private val _downloads = MutableStateFlow<List<SpokenDownload>>(emptyList())
    val downloads: StateFlow<List<SpokenDownload>> = _downloads.asStateFlow()

    init {
        _downloads.value = read()
        updateStates()
    }

    fun find(itemId: String, episodeId: String?): SpokenDownload? =
        _downloads.value.firstOrNull { it.key == progressKey(itemId, episodeId) }

    /** The file on the phone for one audio file, if it has finished downloading. */
    fun localFile(itemId: String, episodeId: String?, ino: String): File? {
        val d = find(itemId, episodeId) ?: return null
        val f = d.files.firstOrNull { it.ino == ino } ?: return null
        val file = File(f.localPath)
        return file.takeIf { it.exists() && it.length() > 0 && stateOf(f.downloadId).first == DownloadState.DONE }
    }

    /** Same as [localFile] when the episode isn't known (the stream URI only carries item and file). */
    fun localFileAny(itemId: String, ino: String): File? =
        _downloads.value.filter { it.itemId == itemId }.firstNotNullOfOrNull { localFile(itemId, it.episodeId, ino) }

    suspend fun downloadBook(detail: AbsBookDetail): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (find(detail.book.itemId, null) != null) return@runCatching
            val files = detail.tracks.map { t -> enqueue(detail.book.itemId, null, t, detail.book.title) }
            save(
                SpokenDownload(
                    itemId = detail.book.itemId, episodeId = null,
                    title = detail.book.title, author = detail.book.author, podcastTitle = "",
                    durationSec = detail.book.durationSec, chapters = detail.chapters,
                    files = files, addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun downloadEpisode(episode: AbsEpisode, author: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (find(episode.itemId, episode.episodeId) != null) return@runCatching
            val ino = episode.ino ?: throw IllegalStateException("This episode isn't on the server yet")
            val track = AbsTrack(ino, 0.0, episode.durationSec, null, "${episode.episodeId}.mp3", 0L)
            val file = enqueue(episode.itemId, episode.episodeId, track, episode.title)
            save(
                SpokenDownload(
                    itemId = episode.itemId, episodeId = episode.episodeId,
                    title = episode.title, author = author, podcastTitle = episode.podcastTitle,
                    durationSec = episode.durationSec, chapters = emptyList(),
                    files = listOf(file), addedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun remove(itemId: String, episodeId: String?) {
        val d = find(itemId, episodeId) ?: return
        d.files.forEach { f ->
            runCatching { manager.remove(f.downloadId) }
            runCatching { File(f.localPath).delete() }
        }
        File(d.files.firstOrNull()?.localPath ?: "").parentFile?.let { dir ->
            if (dir.isDirectory && dir.list().isNullOrEmpty()) dir.delete()
        }
        _downloads.value = _downloads.value.filterNot { it.key == d.key }
        persist()
    }

    /** Re-reads each download's state from DownloadManager. Cheap; called while a list is visible. */
    fun updateStates() {
        _downloads.value = _downloads.value.map { d ->
            var done = 0L
            var total = 0L
            val states = d.files.map { f ->
                val (state, progress) = stateOf(f.downloadId)
                done += progress.first
                total += progress.second
                state
            }
            val overall = when {
                states.isEmpty() -> DownloadState.FAILED
                states.all { it == DownloadState.DONE } -> DownloadState.DONE
                states.any { it == DownloadState.FAILED } -> DownloadState.FAILED
                states.any { it == DownloadState.WAITING_FOR_WIFI } -> DownloadState.WAITING_FOR_WIFI
                states.any { it == DownloadState.RUNNING } -> DownloadState.RUNNING
                else -> DownloadState.QUEUED
            }
            d.copy(state = overall, bytesDone = done, bytesTotal = total)
        }
    }

    val hasActive: Boolean
        get() = _downloads.value.any { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING || it.state == DownloadState.WAITING_FOR_WIFI }

    private suspend fun enqueue(itemId: String, episodeId: String?, track: AbsTrack, title: String): DownloadedFile {
        val ext = track.fileName.substringAfterLast('.', "").takeIf { it.length in 2..5 } ?: "m4b"
        val relative = "$itemId/${episodeId ?: "book"}/${track.ino}.$ext"
        val url = repository.fileUrl(itemId, track.ino)
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setDescription("PixelPlayer Download")
            .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            .setAllowedOverMetered(false)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, DIR, relative)
        val id = manager.enqueue(request)
        val path = File(context.getExternalFilesDir(DIR), relative).absolutePath
        return DownloadedFile(track.ino, track.startOffsetSec, track.durationSec, track.mimeType, track.fileName, path, id)
    }

    private fun stateOf(downloadId: Long): Pair<DownloadState, Pair<Long, Long>> {
        val cursor = runCatching { manager.query(DownloadManager.Query().setFilterById(downloadId)) }.getOrNull()
            ?: return DownloadState.FAILED to (0L to 0L)
        cursor.use { c ->
            if (!c.moveToFirst()) return DownloadState.FAILED to (0L to 0L)
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(0L)
            val state = when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> DownloadState.DONE
                DownloadManager.STATUS_FAILED -> DownloadState.FAILED
                DownloadManager.STATUS_RUNNING -> DownloadState.RUNNING
                DownloadManager.STATUS_PAUSED ->
                    if (reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI || reason == DownloadManager.PAUSED_WAITING_FOR_NETWORK) DownloadState.WAITING_FOR_WIFI
                    else DownloadState.QUEUED
                else -> DownloadState.QUEUED
            }
            return state to (done to total)
        }
    }

    private fun save(d: SpokenDownload) {
        _downloads.value = _downloads.value.filterNot { it.key == d.key } + d
        persist()
        updateStates()
    }

    private fun persist() {
        val arr = JSONArray()
        _downloads.value.forEach { arr.put(toJson(it)) }
        prefs.edit { putString(KEY, arr.toString()) }
    }

    private fun read(): List<SpokenDownload> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, "[]"))
        (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun toJson(d: SpokenDownload) = JSONObject()
        .put("itemId", d.itemId)
        .put("episodeId", d.episodeId ?: JSONObject.NULL)
        .put("title", d.title)
        .put("author", d.author)
        .put("podcastTitle", d.podcastTitle)
        .put("duration", d.durationSec)
        .put("addedAt", d.addedAt)
        .put("chapters", JSONArray().apply { d.chapters.forEach { put(JSONObject().put("s", it.startSec).put("e", it.endSec).put("t", it.title)) } })
        .put("files", JSONArray().apply {
            d.files.forEach {
                put(JSONObject().put("ino", it.ino).put("start", it.startOffsetSec).put("dur", it.durationSec)
                    .put("mime", it.mimeType ?: "").put("name", it.fileName).put("path", it.localPath).put("id", it.downloadId))
            }
        })

    private fun fromJson(o: JSONObject): SpokenDownload {
        val ch = o.optJSONArray("chapters") ?: JSONArray()
        val fs = o.optJSONArray("files") ?: JSONArray()
        return SpokenDownload(
            itemId = o.getString("itemId"),
            episodeId = o.optString("episodeId").takeIf { it.isNotBlank() && !o.isNull("episodeId") },
            title = o.optString("title"),
            author = o.optString("author"),
            podcastTitle = o.optString("podcastTitle"),
            durationSec = o.optDouble("duration", 0.0),
            chapters = (0 until ch.length()).map { val c = ch.getJSONObject(it); AbsChapter(c.optDouble("s"), c.optDouble("e"), c.optString("t")) },
            files = (0 until fs.length()).map {
                val f = fs.getJSONObject(it)
                DownloadedFile(f.optString("ino"), f.optDouble("start"), f.optDouble("dur"), f.optString("mime").ifBlank { null },
                    f.optString("name"), f.optString("path"), f.optLong("id"))
            },
            addedAt = o.optLong("addedAt")
        )
    }

    /** Book metadata for the Downloaded tab when the server can't be reached. */
    fun asBook(d: SpokenDownload): AbsBook = AbsBook(
        itemId = d.itemId, libraryId = "", title = d.title, author = d.author, narrator = "",
        series = emptyList(), durationSec = d.durationSec, addedAt = d.addedAt, hasCover = true
    )

    companion object {
        private const val KEY = "downloads"
        private const val DIR = "spoken"
    }
}
