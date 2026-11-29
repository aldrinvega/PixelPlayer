package com.theveloper.pixelplay.data.audiobookshelf

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.theveloper.pixelplay.data.spoken.ServerAddress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Audiobookshelf Media server: Audiobooks, Podcasts and Listening progress.
 *
 * Lists are cached on disk so the Audiobooks and Podcasts Sections still show something
 * offline. Listening progress is saved on the phone first and sent to the server when it
 * can be; whichever copy was updated last wins.
 */
@Singleton
class AudiobookshelfRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    okHttpClient: OkHttpClient
) {
    private val api = AbsApi(
        okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val authMutex = Mutex()
    private val flushMutex = Mutex()

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, PREFS_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        Timber.e(e, "Audiobookshelf: encrypted prefs unavailable, using plain prefs")
        context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
    }
    private val pendingPrefs: SharedPreferences =
        context.getSharedPreferences("abs_pending_progress", Context.MODE_PRIVATE)
    private val cacheFile = File(context.filesDir, "abs_library_cache.json")

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedInFlow: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _libraries = MutableStateFlow<List<AbsLibrary>>(emptyList())
    val libraries: StateFlow<List<AbsLibrary>> = _libraries.asStateFlow()

    private val _books = MutableStateFlow<List<AbsBook>>(emptyList())
    val books: StateFlow<List<AbsBook>> = _books.asStateFlow()

    private val _podcasts = MutableStateFlow<List<AbsPodcast>>(emptyList())
    val podcasts: StateFlow<List<AbsPodcast>> = _podcasts.asStateFlow()

    private val _recentEpisodes = MutableStateFlow<List<AbsEpisode>>(emptyList())
    val recentEpisodes: StateFlow<List<AbsEpisode>> = _recentEpisodes.asStateFlow()

    /** Episodes the server lists as in progress (books in progress come from [progress]). */
    private val _episodesInProgress = MutableStateFlow<List<AbsEpisode>>(emptyList())
    val episodesInProgress: StateFlow<List<AbsEpisode>> = _episodesInProgress.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, AbsProgress>>(emptyMap())
    val progress: StateFlow<Map<String, AbsProgress>> = _progress.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val detailCache = HashMap<String, Any>()

    init {
        _isLoggedIn.value = !prefs.getString(KEY_SERVER, null).isNullOrBlank() &&
            !prefs.getString(KEY_ACCESS, null).isNullOrBlank()
        scope.launch {
            loadCache()
            loadPendingIntoProgress()
            if (_isLoggedIn.value) refresh()
        }
    }

    // ───────────────────────────── account

    val serverUrl: String? get() = prefs.getString(KEY_SERVER, null)
    val backupUrl: String? get() = prefs.getString(KEY_BACKUP, null)
    val username: String? get() = prefs.getString(KEY_USERNAME, null)
    val isAdmin: Boolean get() = prefs.getBoolean(KEY_ADMIN, false)

    private fun address(): ServerAddress {
        val server = serverUrl ?: throw IllegalStateException("Audiobookshelf isn't connected")
        return addressCache?.takeIf { it.primary == ServerAddress.normalize(server) && it.backup == backupUrl?.takeIf { b -> b.isNotBlank() }?.let(ServerAddress::normalize) }
            ?: ServerAddress(server, backupUrl).also { addressCache = it }
    }
    private var addressCache: ServerAddress? = null

    /** Base address in use right now (main or backup), or null when not connected. */
    fun currentBaseUrl(): String? = runCatching { address().current }.getOrNull()

    suspend fun login(server: String, backup: String?, username: String, password: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val address = ServerAddress(server, backup)
                val tokens = api.login(address, username.trim(), password)
                prefs.edit {
                    putString(KEY_SERVER, address.primary)
                    putString(KEY_BACKUP, address.backup)
                    putString(KEY_USERNAME, tokens.username.ifBlank { username.trim() })
                    putString(KEY_PASSWORD, password)
                    putString(KEY_ACCESS, tokens.accessToken)
                    putString(KEY_REFRESH, tokens.refreshToken)
                    putBoolean(KEY_ADMIN, tokens.isAdmin)
                }
                addressCache = null
                _isLoggedIn.value = true
                scope.launch { refresh() }
                tokens.username.ifBlank { username.trim() }
            }.onFailure { Timber.w(it, "Audiobookshelf login failed") }
        }

    fun logout() {
        prefs.edit { clear() }
        pendingPrefs.edit { clear() }
        cacheFile.delete()
        detailCache.clear()
        addressCache = null
        _isLoggedIn.value = false
        _libraries.value = emptyList()
        _books.value = emptyList()
        _podcasts.value = emptyList()
        _recentEpisodes.value = emptyList()
        _episodesInProgress.value = emptyList()
        _progress.value = emptyMap()
    }

    /** A token that is valid for at least a few more minutes. */
    suspend fun freshToken(): String = authMutex.withLock {
        val current = prefs.getString(KEY_ACCESS, null)
        if (current != null && secondsLeft(current) > 300) return@withLock current
        renewTokenLocked()
    }

    private fun renewTokenLocked(): String {
        val address = address()
        val refresh = prefs.getString(KEY_REFRESH, null)
        val tokens = runCatching { refresh?.let { api.refresh(address, it) } }.getOrNull()
            ?: run {
                val user = username ?: throw IllegalStateException("Not logged in")
                val pass = prefs.getString(KEY_PASSWORD, null) ?: throw IllegalStateException("Not logged in")
                api.login(address, user, pass)
            }
        prefs.edit {
            putString(KEY_ACCESS, tokens.accessToken)
            if (tokens.refreshToken != null) putString(KEY_REFRESH, tokens.refreshToken)
        }
        return tokens.accessToken
    }

    private fun secondsLeft(jwt: String): Long = runCatching {
        val payload = jwt.split('.')[1]
        val decoded = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        val exp = JSONObject(decoded).optLong("exp", 0L)
        if (exp == 0L) Long.MAX_VALUE else exp - System.currentTimeMillis() / 1000
    }.getOrDefault(Long.MAX_VALUE)

    private suspend fun <T> authed(block: (ServerAddress, String) -> T): T {
        val token = freshToken()
        return try {
            block(address(), token)
        } catch (e: AbsHttpException) {
            if (e.code != 401) throw e
            val renewed = authMutex.withLock { renewTokenLocked() }
            block(address(), renewed)
        }
    }

    private suspend fun getJson(path: String): String = authed { a, t -> api.get(a, t, path) }
    private suspend fun send(method: String, path: String, body: Any?): String = authed { a, t -> api.send(a, t, method, path, body) }

    // ───────────────────────────── urls

    /** Covers are served without a token. */
    fun coverUrl(itemId: String): String? = currentBaseUrl()?.let { "$it/api/items/$itemId/cover" }

    /** A direct, authenticated URL to one audio file (used by the stream proxy). */
    suspend fun fileUrl(itemId: String, ino: String): String {
        val token = freshToken()
        return "${address().current}/api/items/$itemId/file/$ino?token=$token"
    }

    /** Hosts the stream proxy may fetch from. */
    fun allowedHosts(): Set<String> = listOfNotNull(serverUrl, backupUrl)
        .mapNotNull { runCatching { java.net.URI(ServerAddress.normalize(it)).host }.getOrNull() }
        .toSet()

    // ───────────────────────────── library

    suspend fun refresh(): Result<Unit> = withContext(Dispatchers.IO) {
        if (!_isLoggedIn.value) return@withContext Result.success(Unit)
        _isRefreshing.value = true
        val result = runCatching {
            val libs = api.parseLibraries(getJson("/api/libraries"))
            val books = ArrayList<AbsBook>()
            val podcasts = ArrayList<AbsPodcast>()
            val raw = JSONObject()
            val rawItems = JSONArray()
            for (lib in libs) {
                val items = api.parseItems(getJson("/api/libraries/${lib.id}/items?limit=0&sort=media.metadata.title"))
                for (i in 0 until items.length()) {
                    val o = items.getJSONObject(i)
                    rawItems.put(o)
                    if (lib.isPodcast) podcasts += api.podcastFrom(o) else books += api.bookFrom(o)
                }
            }
            val recent = ArrayList<AbsEpisode>()
            val rawRecent = JSONArray()
            for (lib in libs.filter { it.isPodcast }) {
                val text = runCatching { getJson("/api/libraries/${lib.id}/recent-episodes?limit=50&page=0") }.getOrNull() ?: continue
                val eps = JSONObject(text).optJSONArray("episodes") ?: continue
                for (i in 0 until eps.length()) {
                    val e = eps.getJSONObject(i)
                    rawRecent.put(e)
                    recent += recentEpisodeFrom(e, podcasts)
                }
            }
            val me = JSONObject(getJson("/api/me"))
            val serverProgress = me.optJSONArray("mediaProgress") ?: JSONArray()
            val inProgressText = runCatching { getJson("/api/me/items-in-progress?limit=50") }.getOrNull()
            val inProgressEpisodes = inProgressText?.let { episodesInProgressFrom(it) } ?: emptyList()

            raw.put("libraries", JSONObject().put("libraries", librariesJson(libs)))
            raw.put("items", rawItems)
            raw.put("recent", rawRecent)
            raw.put("progress", serverProgress)
            raw.put("inProgress", inProgressText ?: "")
            cacheFile.writeText(raw.toString())

            _libraries.value = libs
            _books.value = books
            _podcasts.value = podcasts
            _recentEpisodes.value = recent.sortedByDescending { it.publishedAt }
            _episodesInProgress.value = inProgressEpisodes
            mergeServerProgress((0 until serverProgress.length()).map { api.progressFrom(serverProgress.getJSONObject(it)) })
            _lastError.value = null
            flushPendingProgress()
            Unit
        }.onFailure {
            Timber.w(it, "Audiobookshelf refresh failed")
            _lastError.value = it.message
        }
        _isRefreshing.value = false
        result
    }

    private fun librariesJson(libs: List<AbsLibrary>): JSONArray = JSONArray().apply {
        libs.forEach { l ->
            put(JSONObject().put("id", l.id).put("name", l.name).put("mediaType", l.mediaType).put(
                "folders", JSONArray().apply { l.folders.forEach { put(JSONObject().put("id", it.id).put("fullPath", it.fullPath)) } }
            ))
        }
    }

    private fun recentEpisodeFrom(e: JSONObject, podcasts: List<AbsPodcast>): AbsEpisode {
        val itemId = e.optString("libraryItemId")
        val podcastTitle = e.optJSONObject("podcast")?.optJSONObject("metadata")?.optString("title")
            ?: podcasts.firstOrNull { it.itemId == itemId }?.title ?: ""
        return api.episodeFrom(itemId, podcastTitle, e)
    }

    private fun episodesInProgressFrom(text: String): List<AbsEpisode> {
        val items = JSONObject(text).optJSONArray("libraryItems") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val o = items.getJSONObject(i)
            val ep = o.optJSONObject("recentEpisode") ?: return@mapNotNull null
            val title = o.optJSONObject("media")?.optJSONObject("metadata")?.optString("title").orEmpty()
            api.episodeFrom(o.optString("id"), title, ep)
        }
    }

    private fun loadCache() {
        if (!cacheFile.exists() || !_isLoggedIn.value) return
        runCatching {
            val raw = JSONObject(cacheFile.readText())
            val libs = api.parseLibraries(raw.optJSONObject("libraries")?.toString() ?: "{}")
            val podcastLibs = libs.filter { it.isPodcast }.map { it.id }.toSet()
            val items = raw.optJSONArray("items") ?: JSONArray()
            val books = ArrayList<AbsBook>()
            val podcasts = ArrayList<AbsPodcast>()
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                if (o.optString("libraryId") in podcastLibs || o.optString("mediaType") == "podcast") podcasts += api.podcastFrom(o)
                else books += api.bookFrom(o)
            }
            val recent = raw.optJSONArray("recent") ?: JSONArray()
            val progress = raw.optJSONArray("progress") ?: JSONArray()
            _libraries.value = libs
            _books.value = books
            _podcasts.value = podcasts
            _recentEpisodes.value = (0 until recent.length()).map { recentEpisodeFrom(recent.getJSONObject(it), podcasts) }
                .sortedByDescending { it.publishedAt }
            raw.optString("inProgress").takeIf { it.isNotBlank() }?.let { _episodesInProgress.value = episodesInProgressFrom(it) }
            mergeServerProgress((0 until progress.length()).map { api.progressFrom(progress.getJSONObject(it)) })
        }.onFailure { Timber.w(it, "Audiobookshelf cache unreadable") }
    }

    suspend fun bookDetail(itemId: String, forceNetwork: Boolean = false): Result<AbsBookDetail> = withContext(Dispatchers.IO) {
        if (!forceNetwork) (detailCache[itemId] as? AbsBookDetail)?.let { return@withContext Result.success(it) }
        runCatching {
            api.bookDetailFrom(JSONObject(getJson("/api/items/$itemId?expanded=1"))).also { detailCache[itemId] = it }
        }
    }

    suspend fun podcastDetail(itemId: String, forceNetwork: Boolean = false): Result<AbsPodcastDetail> = withContext(Dispatchers.IO) {
        if (!forceNetwork) (detailCache[itemId] as? AbsPodcastDetail)?.let { return@withContext Result.success(it) }
        runCatching {
            api.podcastDetailFrom(JSONObject(getJson("/api/items/$itemId?expanded=1"))).also { detailCache[itemId] = it }
        }
    }

    fun searchLibrary(query: String): Pair<List<AbsBook>, List<Any>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList<AbsBook>() to emptyList()
        val books = _books.value.filter {
            it.title.lowercase().contains(q) || it.author.lowercase().contains(q) ||
                it.narrator.lowercase().contains(q) || it.series.any { s -> s.lowercase().contains(q) }
        }
        val shows: List<Any> = _podcasts.value.filter { it.title.lowercase().contains(q) || it.author.lowercase().contains(q) }
        val episodes: List<Any> = (_recentEpisodes.value + _episodesInProgress.value)
            .distinctBy { it.episodeId }
            .filter { it.title.lowercase().contains(q) }
        return books to (shows + episodes)
    }

    // ───────────────────────────── listening progress

    private fun mergeServerProgress(server: List<AbsProgress>) {
        val pending = readPending()
        val merged = HashMap<String, AbsProgress>()
        server.forEach { merged[it.key] = it }
        pending.forEach { (key, local) ->
            val remote = merged[key]
            if (remote == null || local.lastUpdate > remote.lastUpdate) merged[key] = local
            else removePending(key) // the server's copy is newer
        }
        _progress.value = merged
    }

    private fun loadPendingIntoProgress() {
        val pending = readPending()
        if (pending.isEmpty()) return
        _progress.value = _progress.value.toMutableMap().apply { pending.forEach { (k, v) -> put(k, v) } }
    }

    /** Saves progress on the phone and sends it to the server in the background. */
    fun saveProgress(itemId: String, episodeId: String?, currentTimeSec: Double, durationSec: Double, finished: Boolean) {
        val p = AbsProgress(itemId, episodeId, currentTimeSec, durationSec, finished, System.currentTimeMillis())
        _progress.value = _progress.value.toMutableMap().apply { put(p.key, p) }
        pendingPrefs.edit { putString(p.key, progressJson(p).toString()) }
        scope.launch { flushPendingProgress() }
    }

    /** Marks an Audiobook or Episode finished (or not) without touching its position. */
    fun setFinished(itemId: String, episodeId: String?, finished: Boolean, durationSec: Double) {
        val existing = _progress.value[progressKey(itemId, episodeId)]
        saveProgress(
            itemId, episodeId,
            currentTimeSec = if (finished) (existing?.currentTimeSec ?: durationSec) else 0.0,
            durationSec = existing?.durationSec?.takeIf { it > 0 } ?: durationSec,
            finished = finished
        )
    }

    suspend fun flushPendingProgress() = flushMutex.withLock {
        if (!_isLoggedIn.value) return@withLock
        for ((key, p) in readPending()) {
            val ok = runCatching {
                val path = "/api/me/progress/${p.itemId}" + (p.episodeId?.let { "/$it" } ?: "")
                val body = JSONObject()
                    .put("currentTime", p.currentTimeSec)
                    .put("duration", p.durationSec)
                    .put("progress", if (p.durationSec > 0) (p.currentTimeSec / p.durationSec).coerceIn(0.0, 1.0) else 0.0)
                    .put("isFinished", p.isFinished)
                send("PATCH", path, body)
            }.isSuccess
            if (!ok) break // offline: keep everything for later
            val now = readPending()[key]
            if (now != null && now.lastUpdate == p.lastUpdate) removePending(key)
        }
    }

    /**
     * Where to start an Audiobook or Episode: the server's position when it is newer than the
     * phone's, otherwise the phone's.
     */
    suspend fun startPosition(itemId: String, episodeId: String?): AbsProgress? = withContext(Dispatchers.IO) {
        val key = progressKey(itemId, episodeId)
        val local = _progress.value[key]
        val remote = runCatching {
            val path = "/api/me/progress/$itemId" + (episodeId?.let { "/$it" } ?: "")
            api.progressFrom(JSONObject(getJson(path)))
        }.getOrNull()
        val winner = when {
            remote == null -> local
            local == null -> remote
            remote.lastUpdate >= local.lastUpdate -> remote
            else -> local
        }
        if (winner != null && winner === remote) {
            removePending(key)
            _progress.value = _progress.value.toMutableMap().apply { put(key, remote) }
        }
        winner
    }

    private fun progressJson(p: AbsProgress) = JSONObject()
        .put("libraryItemId", p.itemId)
        .put("episodeId", p.episodeId ?: JSONObject.NULL)
        .put("currentTime", p.currentTimeSec)
        .put("duration", p.durationSec)
        .put("isFinished", p.isFinished)
        .put("lastUpdate", p.lastUpdate)

    private fun readPending(): Map<String, AbsProgress> = pendingPrefs.all.mapNotNull { (k, v) ->
        runCatching { k to api.progressFrom(JSONObject(v as String)) }.getOrNull()
    }.toMap()

    private fun removePending(key: String) = pendingPrefs.edit { remove(key) }

    // ───────────────────────────── podcasts

    /**
     * Adds a show's RSS feed to the Audiobookshelf podcast library (creating the library the
     * first time), has the server check it daily, keep the newest 10 Episodes, and fetch the
     * latest few right away.
     */
    suspend fun subscribe(feedUrl: String): Result<AbsPodcast> = withContext(Dispatchers.IO) {
        runCatching {
            _podcasts.value.firstOrNull { it.feedUrl.equals(feedUrl, ignoreCase = true) }?.let { return@runCatching it }
            val library = ensurePodcastLibrary()
            val folder = library.folders.firstOrNull() ?: throw IllegalStateException("The Podcasts library has no folder")
            val feed = JSONObject(send("POST", "/api/podcasts/feed", JSONObject().put("rssFeed", feedUrl)))
                .optJSONObject("podcast") ?: throw IllegalStateException("Couldn't read that podcast's feed")
            val md = feed.optJSONObject("metadata") ?: JSONObject()
            val title = md.optString("title").ifBlank { "Podcast" }
            val metadata = JSONObject()
                .put("title", title)
                .put("author", md.optString("author"))
                .put("description", md.optString("description"))
                .put("releaseDate", md.optString("releaseDate"))
                .put("genres", md.optJSONArray("categories") ?: JSONArray())
                .put("feedUrl", feedUrl)
                .put("imageUrl", md.optString("image"))
                .put("itunesPageUrl", md.optString("itunesPageUrl"))
                .put("explicit", md.optBoolean("explicit"))
                .put("language", md.optString("language"))
                .put("type", md.optString("type").ifBlank { "episodic" })
            val body = JSONObject()
                .put("path", folder.fullPath.trimEnd('/') + "/" + safeFolderName(title))
                .put("folderId", folder.id)
                .put("libraryId", library.id)
                .put("media", JSONObject()
                    .put("metadata", metadata)
                    .put("autoDownloadEpisodes", true)
                    .put("autoDownloadSchedule", DAILY_SCHEDULE)
                    .put("maxEpisodesToKeep", KEEP_EPISODES))
            val created = JSONObject(send("POST", "/api/podcasts", body))
            val itemId = created.optString("id")
            runCatching {
                send("PATCH", "/api/items/$itemId/media", JSONObject()
                    .put("autoDownloadEpisodes", true)
                    .put("autoDownloadSchedule", DAILY_SCHEDULE)
                    .put("maxEpisodesToKeep", KEEP_EPISODES))
            }
            val episodes = feed.optJSONArray("episodes") ?: JSONArray()
            if (episodes.length() > 0) {
                val latest = JSONArray()
                for (i in 0 until minOf(3, episodes.length())) latest.put(episodes.getJSONObject(i))
                runCatching { send("POST", "/api/podcasts/$itemId/download-episodes", latest) }
            }
            refresh()
            _podcasts.value.firstOrNull { it.itemId == itemId } ?: api.podcastFrom(created)
        }
    }

    suspend fun unsubscribe(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            send("DELETE", "/api/items/$itemId?hard=0", null)
            refresh()
            Unit
        }
    }

    private suspend fun ensurePodcastLibrary(): AbsLibrary {
        val libs = api.parseLibraries(getJson("/api/libraries"))
        libs.firstOrNull { it.isPodcast }?.let { return it }
        if (!isAdmin) throw IllegalStateException("There's no Podcasts library on the server, and only an admin can create one")
        val bookFolder = libs.firstOrNull { !it.isPodcast }?.folders?.firstOrNull()?.fullPath
            ?: throw IllegalStateException("Couldn't work out where to keep podcasts on the server")
        val parent = bookFolder.trimEnd('/').substringBeforeLast('/')
        val body = JSONObject()
            .put("name", "Podcasts")
            .put("folders", JSONArray().put(JSONObject().put("fullPath", "$parent/Podcasts")))
            .put("mediaType", "podcast")
            .put("icon", "podcast")
            .put("provider", "itunes")
        send("POST", "/api/libraries", body)
        return api.parseLibraries(getJson("/api/libraries")).firstOrNull { it.isPodcast }
            ?: throw IllegalStateException("Couldn't create the Podcasts library")
    }

    private fun safeFolderName(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().take(120).ifBlank { "Podcast" }

    @Suppress("unused")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val PREFS_NAME = "audiobookshelf_prefs"
        private const val KEY_SERVER = "server_url"
        private const val KEY_BACKUP = "backup_url"
        private const val KEY_USERNAME = "username"
        private const val KEY_PASSWORD = "password"
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_ADMIN = "is_admin"
        const val DAILY_SCHEDULE = "0 4 * * *"
        const val KEEP_EPISODES = 10
    }
}
