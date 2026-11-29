package com.theveloper.pixelplay.presentation.spoken

import android.content.Context
import android.widget.Toast
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsBookDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsChapter
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.AbsPodcast
import com.theveloper.pixelplay.data.audiobookshelf.AbsPodcastDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsProgress
import com.theveloper.pixelplay.data.audiobookshelf.AbsTrack
import com.theveloper.pixelplay.data.audiobookshelf.AudiobookshelfRepository
import com.theveloper.pixelplay.data.audiobookshelf.progressKey
import com.theveloper.pixelplay.data.helper.AbbBookInfo
import com.theveloper.pixelplay.data.helper.AbbGet
import com.theveloper.pixelplay.data.helper.AbbResult
import com.theveloper.pixelplay.data.helper.HelperRepository
import com.theveloper.pixelplay.data.podcast.DirectoryShow
import com.theveloper.pixelplay.data.podcast.PodcastDirectory
import com.theveloper.pixelplay.data.spoken.SpokenDownload
import com.theveloper.pixelplay.data.spoken.SpokenDownloads
import com.theveloper.pixelplay.data.spoken.SpokenMedia
import com.theveloper.pixelplay.data.spoken.SpokenProgressReporter
import com.theveloper.pixelplay.data.spoken.SpokenRef
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

enum class LibrarySection { MUSIC, AUDIOBOOKS, PODCASTS }

data class SpokenAuthor(val name: String, val books: List<AbsBook>)
data class SpokenSeries(val name: String, val books: List<AbsBook>)

/** Loading state for a screen that fetches one thing. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

@HiltViewModel
class SpokenViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val repository: AudiobookshelfRepository,
    private val helper: HelperRepository,
    private val directory: PodcastDirectory,
    val downloads: SpokenDownloads,
    private val reporter: SpokenProgressReporter
) : ViewModel() {

    private val prefs = context.getSharedPreferences("library_section", Context.MODE_PRIVATE)

    // ───────────────────────────── Sections

    private val _section = MutableStateFlow(
        runCatching { LibrarySection.valueOf(prefs.getString("section", null) ?: "MUSIC") }.getOrDefault(LibrarySection.MUSIC)
    )
    val section: StateFlow<LibrarySection> = _section.asStateFlow()

    fun selectSection(s: LibrarySection) {
        _section.value = s
        prefs.edit { putString("section", s.name) }
    }

    private val _audiobookTab = MutableStateFlow(prefs.getInt("audiobookTab", 0))
    val audiobookTab: StateFlow<Int> = _audiobookTab.asStateFlow()
    fun setAudiobookTab(i: Int) { _audiobookTab.value = i; prefs.edit { putInt("audiobookTab", i) } }

    private val _podcastTab = MutableStateFlow(prefs.getInt("podcastTab", 0))
    val podcastTab: StateFlow<Int> = _podcastTab.asStateFlow()
    fun setPodcastTab(i: Int) { _podcastTab.value = i; prefs.edit { putInt("podcastTab", i) } }

    // ───────────────────────────── library

    val isLoggedIn = repository.isLoggedInFlow
    val isRefreshing = repository.isRefreshing
    val lastError = repository.lastError
    val books = repository.books
    val podcasts = repository.podcasts
    val progress = repository.progress
    val latestEpisodes = repository.recentEpisodes

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    fun coverUrl(itemId: String): String? = repository.coverUrl(itemId)

    val continueBooks: StateFlow<List<AbsBook>> = combine(books, progress, downloads.downloads) { books, progress, dls ->
        val known = books.associateBy { it.itemId }
        val all = known + dls.filter { !it.isEpisode && it.itemId !in known }.associate { it.itemId to downloads.asBook(it) }
        progress.values
            .filter { it.episodeId == null && !it.isFinished && it.currentTimeSec > 1.0 }
            .sortedByDescending { it.lastUpdate }
            .mapNotNull { all[it.itemId] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val authors: StateFlow<List<SpokenAuthor>> = books.map { list ->
        list.flatMap { b -> b.author.split(", ", " & ").map { it.trim() }.filter { it.isNotBlank() }.map { it to b } }
            .groupBy({ it.first }, { it.second })
            .map { (name, bs) -> SpokenAuthor(name, bs.sortedBy { it.title }) }
            .sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val series: StateFlow<List<SpokenSeries>> = books.map { list ->
        list.flatMap { b -> b.series.map { it to b } }
            .groupBy({ it.first }, { it.second })
            .map { (name, bs) -> SpokenSeries(name, bs.sortedBy { it.title }) }
            .sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedBooks: StateFlow<List<SpokenDownload>> = downloads.downloads
        .map { list -> list.filter { !it.isEpisode }.sortedByDescending { it.addedAt } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadedEpisodes: StateFlow<List<SpokenDownload>> = downloads.downloads
        .map { list -> list.filter { it.isEpisode }.sortedByDescending { it.addedAt } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val continueEpisodes: StateFlow<List<AbsEpisode>> = combine(
        repository.episodesInProgress, latestEpisodes, progress
    ) { inProgress, latest, progress ->
        (inProgress + latest).distinctBy { it.episodeId }
            .mapNotNull { e -> progress[progressKey(e.itemId, e.episodeId)]?.let { p -> e to p } }
            .filter { (_, p) -> !p.isFinished && p.currentTimeSec > 1.0 }
            .sortedByDescending { (_, p) -> p.lastUpdate }
            .map { it.first }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun progressOf(itemId: String, episodeId: String?): AbsProgress? = progress.value[progressKey(itemId, episodeId)]

    /** Keeps the Downloaded tabs' progress fresh while something is downloading. */
    private var downloadPoll: Job? = null
    fun watchDownloads(active: Boolean) {
        downloadPoll?.cancel()
        if (!active) return
        downloadPoll = viewModelScope.launch {
            while (isActive) {
                downloads.updateStates()
                delay(if (downloads.hasActive) 1_500 else 10_000)
            }
        }
    }

    // ───────────────────────────── details

    private val _bookDetail = MutableStateFlow<Load<AbsBookDetail>>(Load.Loading)
    val bookDetail: StateFlow<Load<AbsBookDetail>> = _bookDetail.asStateFlow()

    fun loadBook(itemId: String) {
        _bookDetail.value = Load.Loading
        viewModelScope.launch {
            val detail = repository.bookDetail(itemId, forceNetwork = true).getOrNull() ?: offlineBookDetail(itemId)
            _bookDetail.value = detail?.let { Load.Ready(it) } ?: Load.Failed("Couldn't load this book. Check the connection to Audiobookshelf.")
        }
    }

    private val _podcastDetail = MutableStateFlow<Load<AbsPodcastDetail>>(Load.Loading)
    val podcastDetail: StateFlow<Load<AbsPodcastDetail>> = _podcastDetail.asStateFlow()

    fun loadPodcast(itemId: String) {
        _podcastDetail.value = Load.Loading
        viewModelScope.launch {
            val result = repository.podcastDetail(itemId, forceNetwork = true)
            _podcastDetail.value = result.fold(
                onSuccess = { Load.Ready(it) },
                onFailure = { e ->
                    val offline = offlinePodcastDetail(itemId)
                    offline?.let { Load.Ready(it) } ?: Load.Failed(e.message ?: "Couldn't load this podcast")
                }
            )
        }
    }

    private fun offlineBookDetail(itemId: String): AbsBookDetail? {
        val d = downloads.find(itemId, null) ?: return null
        return AbsBookDetail(
            book = repository.books.value.firstOrNull { it.itemId == itemId } ?: downloads.asBook(d),
            description = "",
            tracks = d.files.map { AbsTrack(it.ino, it.startOffsetSec, it.durationSec, it.mimeType, it.fileName, 0L) },
            chapters = d.chapters
        )
    }

    private fun offlinePodcastDetail(itemId: String): AbsPodcastDetail? {
        val podcast = repository.podcasts.value.firstOrNull { it.itemId == itemId } ?: return null
        val eps = downloads.downloads.value.filter { it.itemId == itemId && it.isEpisode }.map { d ->
            AbsEpisode(d.itemId, d.episodeId!!, d.title, d.podcastTitle, "", d.addedAt, d.durationSec, d.files.firstOrNull()?.ino)
        }
        return AbsPodcastDetail(podcast, "", eps)
    }

    /** Chapters of the Audiobook a queue item belongs to (for the player's chapter list). */
    suspend fun chaptersFor(itemId: String): List<AbsChapter> =
        repository.bookDetail(itemId).getOrNull()?.chapters ?: downloads.find(itemId, null)?.chapters ?: emptyList()

    // ───────────────────────────── playback

    fun playBook(player: PlayerViewModel, book: AbsBook, atSec: Double? = null) {
        viewModelScope.launch {
            val detail = repository.bookDetail(book.itemId).getOrNull() ?: offlineBookDetail(book.itemId)
            if (detail == null || detail.tracks.isEmpty()) {
                toast("This book can't be played right now")
                return@launch
            }
            val songs = SpokenMedia.bookSongs(detail, repository.coverUrl(book.itemId), downloads)
            val startSec = atSec ?: resumePosition(book.itemId, null)
            val (song, offset) = SpokenMedia.locate(songs, (startSec * 1000).toLong()) ?: return@launch
            player.playSongs(songs, song, queueName = book.title)
            seekWhenStarted(player, song.id, offset)
        }
    }

    fun playEpisode(player: PlayerViewModel, episode: AbsEpisode, author: String = "") {
        viewModelScope.launch {
            val song = SpokenMedia.episodeSong(episode, author, repository.coverUrl(episode.itemId), downloads)
            if (song == null) {
                toast("This episode isn't on the server yet")
                return@launch
            }
            val startSec = resumePosition(episode.itemId, episode.episodeId)
            player.playSongs(listOf(song), song, queueName = episode.podcastTitle)
            seekWhenStarted(player, song.id, (startSec * 1000).toLong())
        }
    }

    fun playDownload(player: PlayerViewModel, d: SpokenDownload) {
        if (d.isEpisode) {
            playEpisode(player, AbsEpisode(d.itemId, d.episodeId!!, d.title, d.podcastTitle, "", d.addedAt, d.durationSec, d.files.firstOrNull()?.ino), d.author)
        } else {
            playBook(player, repository.books.value.firstOrNull { it.itemId == d.itemId } ?: downloads.asBook(d))
        }
    }

    /** Start of a chapter: seek inside the current file when possible, otherwise rebuild the queue. */
    fun playChapter(player: PlayerViewModel, itemId: String, chapter: AbsChapter) {
        val currentId = player.stablePlayerState.value.currentSong?.id
        val current = SpokenRef.parse(currentId)
        val queue = player.playerUiState.value.currentPlaybackQueue
        if (current != null && current.itemId == itemId) {
            val located = SpokenMedia.locate(queue.filter { SpokenRef.parse(it.id)?.itemId == itemId }, (chapter.startSec * 1000).toLong())
            if (located != null && located.first.id == currentId) {
                player.seekTo(located.second)
                if (!player.stablePlayerState.value.isPlaying) player.playPause()
                return
            }
        }
        val book = repository.books.value.firstOrNull { it.itemId == itemId }
            ?: downloads.find(itemId, null)?.let { downloads.asBook(it) } ?: return
        playBook(player, book, atSec = chapter.startSec)
    }

    /** Back or forward a few seconds inside an Audiobook or Episode. */
    fun skip(player: PlayerViewModel, deltaMs: Long) {
        val state = player.stablePlayerState.value
        val position = player.currentPlaybackPosition.value
        val duration = state.totalDuration.takeIf { it > 0 } ?: state.currentSong?.duration ?: 0L
        val target = position + deltaMs
        when {
            target < 0 -> player.seekTo(0)
            duration > 0 && target >= duration -> player.nextSong()
            else -> player.seekTo(target)
        }
    }

    val speed: StateFlow<Float> = reporter.speed

    fun cycleSpeed() {
        val speeds = SpokenProgressReporter.SPEEDS
        val i = speeds.indexOfFirst { it >= speed.value - 0.01f }
        reporter.setSpeed(speeds[(if (i < 0) 0 else i + 1) % speeds.size])
    }

    private suspend fun resumePosition(itemId: String, episodeId: String?): Double {
        val p = withTimeoutOrNull(4_000) { repository.startPosition(itemId, episodeId) }
            ?: repository.progress.value[progressKey(itemId, episodeId)]
        return if (p == null || p.isFinished) 0.0 else p.currentTimeSec
    }

    private suspend fun seekWhenStarted(player: PlayerViewModel, songId: String, offsetMs: Long) {
        if (offsetMs < 1_500) return
        val started = withTimeoutOrNull(10_000) {
            player.stablePlayerState.first { it.currentSong?.id == songId }
        }
        if (started != null) {
            delay(250)
            player.seekTo(offsetMs)
        }
    }

    // ───────────────────────────── Downloads and finished state

    fun downloadBook(itemId: String) {
        viewModelScope.launch {
            val detail = repository.bookDetail(itemId).getOrNull()
            if (detail == null) {
                toast("Couldn't reach Audiobookshelf")
                return@launch
            }
            downloads.downloadBook(detail)
                .onSuccess { toast("Downloading on Wi-Fi") }
                .onFailure { toast(it.message ?: "Download failed") }
        }
    }

    fun downloadEpisode(episode: AbsEpisode, author: String) {
        viewModelScope.launch {
            downloads.downloadEpisode(episode, author)
                .onSuccess { toast("Downloading on Wi-Fi") }
                .onFailure { toast(it.message ?: "Download failed") }
        }
    }

    fun removeDownload(itemId: String, episodeId: String?) = downloads.remove(itemId, episodeId)

    fun setFinished(itemId: String, episodeId: String?, finished: Boolean, durationSec: Double) =
        repository.setFinished(itemId, episodeId, finished, durationSec)

    // ───────────────────────────── Podcasts: Discover and Subscriptions

    val directoryGenres = PodcastDirectory.GENRES

    private val _suggested = MutableStateFlow<Load<List<DirectoryShow>>>(Load.Loading)
    val suggested: StateFlow<Load<List<DirectoryShow>>> = _suggested.asStateFlow()

    private val _top = MutableStateFlow<Load<List<DirectoryShow>>>(Load.Loading)
    val top: StateFlow<Load<List<DirectoryShow>>> = _top.asStateFlow()

    private val _selectedGenre = MutableStateFlow<String?>(null)
    val selectedGenre: StateFlow<String?> = _selectedGenre.asStateFlow()

    private val _directoryResults = MutableStateFlow<Load<List<DirectoryShow>>?>(null)
    val directoryResults: StateFlow<Load<List<DirectoryShow>>?> = _directoryResults.asStateFlow()

    private val _directoryQuery = MutableStateFlow("")
    val directoryQuery: StateFlow<String> = _directoryQuery.asStateFlow()

    private var discoverLoaded = false
    fun loadDiscover() {
        if (discoverLoaded) return
        discoverLoaded = true
        viewModelScope.launch {
            _suggested.value = directory.suggested().fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Unavailable") })
        }
        selectGenre(null)
    }

    fun selectGenre(genreId: String?) {
        _selectedGenre.value = genreId
        _top.value = Load.Loading
        viewModelScope.launch {
            _top.value = directory.top(genreId).fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Unavailable") })
        }
    }

    fun searchDirectory(query: String) {
        _directoryQuery.value = query
        if (query.isBlank()) {
            _directoryResults.value = null
            return
        }
        _directoryResults.value = Load.Loading
        viewModelScope.launch {
            _directoryResults.value = directory.search(query).fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Search failed") })
        }
    }

    private val _subscribing = MutableStateFlow<Set<String>>(emptySet())
    val subscribing: StateFlow<Set<String>> = _subscribing.asStateFlow()

    fun isSubscribed(feedUrl: String): AbsPodcast? =
        podcasts.value.firstOrNull { it.feedUrl.equals(feedUrl, ignoreCase = true) }

    fun subscribe(show: DirectoryShow, onDone: (AbsPodcast) -> Unit = {}) {
        if (show.feedUrl in _subscribing.value) return
        _subscribing.value = _subscribing.value + show.feedUrl
        viewModelScope.launch {
            repository.subscribe(show.feedUrl)
                .onSuccess {
                    toast("Subscribed to ${it.title}")
                    onDone(it)
                }
                .onFailure { toast(it.message ?: "Couldn't subscribe") }
            _subscribing.value = _subscribing.value - show.feedUrl
        }
    }

    fun unsubscribe(itemId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.unsubscribe(itemId)
                .onSuccess { onDone() }
                .onFailure { toast(it.message ?: "Couldn't unsubscribe") }
        }
    }

    // ───────────────────────────── Gets (AudioBook Bay through the Helper)

    val isHelperConnected = helper.isConnectedFlow

    private val _getQuery = MutableStateFlow("")
    val getQuery: StateFlow<String> = _getQuery.asStateFlow()

    private val _getResults = MutableStateFlow<Load<List<AbbResult>>?>(null)
    val getResults: StateFlow<Load<List<AbbResult>>?> = _getResults.asStateFlow()

    private val _gets = MutableStateFlow<List<AbbGet>>(emptyList())
    val gets: StateFlow<List<AbbGet>> = _gets.asStateFlow()

    private val _getsError = MutableStateFlow<String?>(null)
    val getsError: StateFlow<String?> = _getsError.asStateFlow()

    fun setGetQuery(q: String) { _getQuery.value = q }

    fun searchGets(query: String = _getQuery.value) {
        _getQuery.value = query
        if (query.trim().length < 2) return
        _getResults.value = Load.Loading
        viewModelScope.launch {
            _getResults.value = helper.search(query).fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Search failed") })
        }
    }

    suspend fun getInfo(path: String): Result<AbbBookInfo> = helper.bookInfo(path)

    fun startGet(result: AbbResult, onDone: () -> Unit) {
        viewModelScope.launch {
            helper.get(result.path, result.title)
                .onSuccess {
                    toast("Getting “${result.title}”. It will appear in your library when it's done.")
                    refreshGets()
                    onDone()
                }
                .onFailure { toast(it.message ?: "Couldn't start the Get") }
        }
    }

    private var getsPoll: Job? = null
    fun watchGets(active: Boolean) {
        getsPoll?.cancel()
        if (!active) return
        getsPoll = viewModelScope.launch {
            while (isActive) {
                refreshGets()
                delay(3_000)
            }
        }
    }

    private suspend fun refreshGets() {
        if (!helper.isConnectedFlow.value) return
        helper.gets()
            .onSuccess { _gets.value = it; _getsError.value = null }
            .onFailure { _getsError.value = it.message }
    }

    // ───────────────────────────── Music Gets (Soulseek through the Helper, into Navidrome)

    /** Music's GET pill: shows the Get page instead of the music tabs. */
    private val _showMusicGet = MutableStateFlow(false)
    val showMusicGet: StateFlow<Boolean> = _showMusicGet.asStateFlow()
    fun setShowMusicGet(show: Boolean) { _showMusicGet.value = show }

    /** "search" lists Soulseek results; "ask" lets the AI librarian pick one. */
    private val _songMode = MutableStateFlow("search")
    val songMode: StateFlow<String> = _songMode.asStateFlow()
    fun setSongMode(mode: String) { _songMode.value = mode }

    private val _songQuery = MutableStateFlow("")
    val songQuery: StateFlow<String> = _songQuery.asStateFlow()
    fun setSongQuery(q: String) { _songQuery.value = q }

    private val _songResults = MutableStateFlow<Load<com.theveloper.pixelplay.data.helper.SongSearchPage>?>(null)
    val songResults: StateFlow<Load<com.theveloper.pixelplay.data.helper.SongSearchPage>?> = _songResults.asStateFlow()

    private val _librarian = MutableStateFlow<Load<com.theveloper.pixelplay.data.helper.LibrarianAnswer>?>(null)
    val librarian: StateFlow<Load<com.theveloper.pixelplay.data.helper.LibrarianAnswer>?> = _librarian.asStateFlow()

    private val _songDownloads = MutableStateFlow<List<com.theveloper.pixelplay.data.helper.SongDownload>>(emptyList())
    val songDownloads: StateFlow<List<com.theveloper.pixelplay.data.helper.SongDownload>> = _songDownloads.asStateFlow()

    private var songJob: Job? = null

    fun submitSong(query: String = _songQuery.value) {
        _songQuery.value = query
        val q = query.trim()
        songJob?.cancel()
        if (q.length < 2) {
            _songResults.value = null
            _librarian.value = null
            return
        }
        if (_songMode.value == "ask") askLibrarian(q) else searchSongs(q)
    }

    private fun searchSongs(q: String) {
        _librarian.value = null
        _songResults.value = Load.Loading
        songJob = viewModelScope.launch {
            val id = helper.songSearch(q).getOrElse {
                _songResults.value = Load.Failed(it.message ?: "Soulseek search failed")
                return@launch
            }
            // slskd keeps collecting answers for ~12 s; show them as they come.
            repeat(12) {
                delay(1_500)
                helper.songResults(id).onSuccess { page ->
                    if (page.results.isNotEmpty() || page.done) _songResults.value = Load.Ready(page)
                    if (page.done) return@launch
                }
            }
            if (_songResults.value is Load.Loading) {
                _songResults.value = Load.Ready(com.theveloper.pixelplay.data.helper.SongSearchPage(true, 0, emptyList()))
            }
        }
    }

    private fun askLibrarian(q: String) {
        _songResults.value = null
        _librarian.value = Load.Loading
        songJob = viewModelScope.launch {
            val job = helper.songAsk(q).getOrElse {
                _librarian.value = Load.Failed(it.message ?: "The librarian isn't available")
                return@launch
            }
            repeat(60) {
                delay(2_000)
                helper.songAskJob(job).onSuccess { answer ->
                    if (answer.isDone) {
                        _librarian.value = if (answer.state == "error") Load.Failed(answer.error ?: "The librarian couldn't find it")
                        else Load.Ready(answer)
                        return@launch
                    }
                }
            }
            _librarian.value = Load.Failed("The librarian took too long. Try a plain search.")
        }
    }

    fun getSong(result: com.theveloper.pixelplay.data.helper.SongResult, album: Boolean, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            helper.songGet(result, album)
                .onSuccess { n ->
                    toast(if (n == 1) "Getting “${result.name}”" else "Getting $n songs from “${result.folderName}”")
                    // Fallback: sync Navidrome in a few minutes even if this screen is closed.
                    scheduleNavidromeSync("soulseek_fallback_sync", minutes = 6)
                    refreshSongDownloads()
                    onDone()
                }
                .onFailure { toast(it.message ?: "Couldn't start the Get") }
        }
    }

    private var songDownloadsPoll: Job? = null
    private val seenFinished = HashSet<String>()
    private var downloadsPrimed = false

    fun watchSongDownloads(active: Boolean) {
        songDownloadsPoll?.cancel()
        if (!active) return
        songDownloadsPoll = viewModelScope.launch {
            while (isActive) {
                refreshSongDownloads()
                delay(3_000)
            }
        }
    }

    private suspend fun refreshSongDownloads() {
        if (!helper.isConnectedFlow.value) return
        helper.songDownloads().onSuccess { list ->
            _songDownloads.value = list
            val finished = list.filter { it.isFinished && it.succeeded }.map { it.name + it.at }
            val fresh = finished.filter { it !in seenFinished }
            seenFinished += finished
            // First look only learns what was already done; after that, new finishes trigger a sync
            // once tagging and Navidrome's rescan have had time to run.
            if (downloadsPrimed && fresh.isNotEmpty()) scheduleNavidromeSync("soulseek_navidrome_sync", minutes = 0, seconds = 90)
            downloadsPrimed = true
        }
    }

    private fun scheduleNavidromeSync(name: String, minutes: Long, seconds: Long = 0) {
        val request = androidx.work.OneTimeWorkRequestBuilder<com.theveloper.pixelplay.data.worker.NavidromeSyncWorker>()
            .setInputData(androidx.work.workDataOf(
                com.theveloper.pixelplay.data.worker.NavidromeSyncWorker.KEY_SYNC_TYPE to
                    com.theveloper.pixelplay.data.worker.NavidromeSyncWorker.SYNC_TYPE_ALL
            ))
            .setInitialDelay(minutes * 60 + seconds, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        androidx.work.WorkManager.getInstance(context)
            .enqueueUniqueWork(name, androidx.work.ExistingWorkPolicy.REPLACE, request)
    }

    /** From the Search screen: open Music's Get page with this search running. */
    fun openSongGet(query: String) {
        selectSection(LibrarySection.MUSIC)
        _showMusicGet.value = true
        _songMode.value = "search"
        submitSong(query)
    }

    // ───────────────────────────── search (Search screen)

    fun searchLibrary(query: String) = repository.searchLibrary(query)

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
