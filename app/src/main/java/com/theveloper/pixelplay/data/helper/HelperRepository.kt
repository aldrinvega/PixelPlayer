package com.theveloper.pixelplay.data.helper

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.theveloper.pixelplay.data.spoken.ServerAddress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** One AudioBook Bay search result, as the Helper returns it. */
@Immutable
data class AbbResult(
    val path: String,
    val title: String,
    val author: String,
    val coverUrl: String,
    val language: String,
    val category: String,
    val format: String,
    val bitrate: String,
    val size: String,
    val posted: String
)

@Immutable
data class AbbBookInfo(
    val lengthText: String,
    val unabridged: Boolean,
    val narrator: String
)

/** A Get that qBittorrent is working on (or has finished). */
@Immutable
data class AbbGet(
    val name: String,
    val percent: Int,
    val state: String,
    val speedBytes: Long,
    val etaSeconds: Long,
    val sizeBytes: Long
)

/** One Soulseek file found by a search (or picked by the librarian). */
@Immutable
data class SongResult(
    val searchId: String,
    val user: String,
    val file: String,
    val size: Long,
    val name: String,
    val folder: String,
    val folderFiles: Int,
    val quality: String,
    val lengthSec: Int,
    val freeSlot: Boolean,
    val score: Double
) {
    /** The folder's last part, usually "Artist - Album". */
    val folderName: String get() = folder.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/')
}

@Immutable
data class SongSearchPage(val done: Boolean, val responses: Int, val results: List<SongResult>)

@Immutable
data class LibrarianAnswer(
    val state: String,
    val choice: SongResult?,
    val why: String,
    val candidates: List<SongResult>,
    val error: String?
) {
    val isDone: Boolean get() = state == "done" || state == "error"
}

/** A Soulseek file being fetched into the Navidrome music folder. */
@Immutable
data class SongDownload(val name: String, val state: String, val percent: Int, val at: String) {
    val isFinished: Boolean get() = state.startsWith("Completed")
    val succeeded: Boolean get() = state.contains("Succeeded")
}

/**
 * The self-hosted Helper that both phones use. Here it only does Gets: AudioBook Bay search,
 * book details, handing a book to qBittorrent, and qBittorrent's progress.
 */
@Singleton
class HelperRepository @Inject constructor(
    @ApplicationContext context: Context,
    okHttpClient: OkHttpClient
) {
    private val client = okHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS) // AudioBook Bay searches are slow
        .build()

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, PREFS_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        Timber.e(e, "Helper: encrypted prefs unavailable, using plain prefs")
        context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
    }

    private val _isConnected = MutableStateFlow(!prefs.getString(KEY_URL, null).isNullOrBlank())
    val isConnectedFlow: StateFlow<Boolean> = _isConnected.asStateFlow()

    val url: String? get() = prefs.getString(KEY_URL, null)
    val backupUrl: String? get() = prefs.getString(KEY_BACKUP, null)

    private var addressCache: ServerAddress? = null
    private fun address(): ServerAddress {
        val main = url ?: throw IllegalStateException("The Helper isn't connected")
        val cached = addressCache
        if (cached != null && cached.primary == ServerAddress.normalize(main)) return cached
        return ServerAddress(main, backupUrl).also { addressCache = it }
    }

    private val token: String get() = prefs.getString(KEY_TOKEN, null) ?: ""

    /** Checks the address and token with a real (cheap) call, then saves them. */
    suspend fun connect(main: String, backup: String?, token: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val address = ServerAddress(main, backup)
            address.call { base -> getJson(base, "/abb/downloads", mapOf("key" to token.trim())) }
            prefs.edit {
                putString(KEY_URL, address.primary)
                putString(KEY_BACKUP, address.backup)
                putString(KEY_TOKEN, token.trim())
            }
            addressCache = null
            _isConnected.value = true
            Unit
        }
    }

    fun disconnect() {
        prefs.edit { clear() }
        addressCache = null
        _isConnected.value = false
    }

    suspend fun search(query: String): Result<List<AbbResult>> = call("/abb/search", mapOf("q" to query.trim())) { o ->
        val arr = o.optJSONArray("results")
        (0 until (arr?.length() ?: 0)).map { i ->
            val r = arr!!.getJSONObject(i)
            AbbResult(
                path = r.optString("path"),
                title = r.optString("title"),
                author = r.optString("author"),
                coverUrl = r.optString("cover"),
                language = r.optString("language"),
                category = r.optString("category"),
                format = r.optString("format"),
                bitrate = r.optString("bitrate"),
                size = r.optString("size"),
                posted = r.optString("posted")
            )
        }
    }

    suspend fun bookInfo(path: String): Result<AbbBookInfo> = call("/abb/book", mapOf("path" to path)) { o ->
        AbbBookInfo(
            lengthText = o.optString("length"),
            unabridged = o.optBoolean("unabridged"),
            narrator = o.optString("narrator")
        )
    }

    /** Starts a Get: the Helper hands the book to qBittorrent, which saves it for Audiobookshelf. */
    suspend fun get(path: String, name: String): Result<Unit> = call("/abb/get", mapOf("path" to path, "name" to name)) { }

    suspend fun gets(): Result<List<AbbGet>> = call("/abb/downloads", emptyMap()) { o ->
        val arr = o.optJSONArray("downloads")
        (0 until (arr?.length() ?: 0)).map { i ->
            val d = arr!!.getJSONObject(i)
            AbbGet(
                name = d.optString("name"),
                percent = d.optInt("percent"),
                state = d.optString("state"),
                speedBytes = d.optLong("speed"),
                etaSeconds = d.optLong("eta"),
                sizeBytes = d.optLong("size")
            )
        }
    }

    // ───────────────────────────── Soulseek (music Gets into Navidrome)

    /** Starts a Soulseek search; returns its id. Results arrive over the next ~12 s. */
    suspend fun songSearch(query: String): Result<String> =
        call("/slsk/search", mapOf("q" to query.trim())) { it.optString("id") }

    suspend fun songResults(searchId: String): Result<SongSearchPage> = call("/slsk/results", mapOf("id" to searchId)) { o ->
        val arr = o.optJSONArray("results")
        SongSearchPage(
            done = o.optBoolean("done"),
            responses = o.optInt("responses"),
            results = (0 until (arr?.length() ?: 0)).map { songResultFrom(searchId, arr!!.getJSONObject(it)) }
        )
    }

    /** Asks the AI librarian to find the best file; returns a job id. */
    suspend fun songAsk(text: String): Result<String> =
        call("/slsk/ask", mapOf("q" to text.trim(), "kind" to "song")) { it.optString("job") }

    suspend fun songAskJob(job: String): Result<LibrarianAnswer> = call("/slsk/job", mapOf("job" to job)) { o ->
        val searchId = o.optString("id")
        val choice = o.optJSONObject("choice")?.let { songResultFrom(searchId, it) }
        val cands = o.optJSONArray("candidates")
        LibrarianAnswer(
            state = o.optString("state"),
            choice = choice,
            why = o.optString("why"),
            candidates = (0 until (cands?.length() ?: 0)).mapNotNull { i ->
                cands!!.optJSONObject(i)?.let { songResultFrom(searchId, it) }
            },
            error = o.optString("error").takeIf { it.isNotBlank() }
        )
    }

    /** Queues one song, or its whole folder when [album] is true. Returns the number of files queued. */
    suspend fun songGet(result: SongResult, album: Boolean): Result<Int> = call(
        "/slsk/get",
        mapOf(
            "id" to result.searchId, "user" to result.user, "file" to result.file,
            "size" to result.size.toString(), "album" to if (album) "1" else "0"
        )
    ) { it.optInt("queued") }

    suspend fun songDownloads(): Result<List<SongDownload>> = call("/slsk/downloads", emptyMap()) { o ->
        val arr = o.optJSONArray("downloads")
        (0 until (arr?.length() ?: 0)).map { i ->
            val d = arr!!.getJSONObject(i)
            SongDownload(d.optString("name"), d.optString("state"), d.optInt("percent"), d.optString("at"))
        }
    }

    private fun songResultFrom(searchId: String, r: JSONObject) = SongResult(
        searchId = searchId,
        user = r.optString("user"),
        file = r.optString("file"),
        size = r.optLong("size"),
        name = r.optString("name").ifBlank { r.optString("file").substringAfterLast('\\').substringAfterLast('/') },
        folder = r.optString("folder"),
        folderFiles = r.optInt("folderFiles", 1),
        quality = r.optString("quality"),
        lengthSec = r.optInt("length"),
        freeSlot = r.optBoolean("free"),
        score = r.optDouble("score", 0.0)
    )

    private suspend fun <T> call(path: String, params: Map<String, String>, parse: (JSONObject) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = params + ("key" to token)
                parse(address().call { base -> getJson(base, path, all) })
            }
        }

    private fun getJson(base: String, path: String, params: Map<String, String>): JSONObject {
        val url = (base + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
            val text = resp.body.string()
            val obj = runCatching { JSONObject(text) }.getOrNull()
            if (!resp.isSuccessful) {
                val message = obj?.optString("error")?.takeIf { it.isNotBlank() } ?: when (resp.code) {
                    401 -> "The Helper token is wrong"
                    else -> "Helper error ${resp.code}"
                }
                throw IOException(message)
            }
            return obj ?: throw IOException("Unexpected reply from the Helper")
        }
    }

    companion object {
        private const val PREFS_NAME = "helper_prefs"
        private const val KEY_URL = "url"
        private const val KEY_BACKUP = "backup_url"
        private const val KEY_TOKEN = "token"
    }
}
