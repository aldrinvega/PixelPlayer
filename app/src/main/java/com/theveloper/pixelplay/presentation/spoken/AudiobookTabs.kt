package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsProgress
import com.theveloper.pixelplay.data.helper.AbbGet
import com.theveloper.pixelplay.data.helper.AbbResult
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.spoken.DownloadState
import com.theveloper.pixelplay.data.spoken.SpokenDownload
import com.theveloper.pixelplay.presentation.screens.AlbumGridItemRedesigned
import com.theveloper.pixelplay.presentation.screens.AlbumListItem
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@Composable
fun AudiobookTab(
    page: Int,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    open: SpokenNavigation,
    isVisible: Boolean
) {
    val loggedIn by vm.isLoggedIn.collectAsStateWithLifecycle()
    val bottom = spokenListBottomPadding(player)
    val connect = rememberConnectAudiobookshelf()
    val tab = AUDIOBOOK_TABS[page]
    if (!loggedIn && tab != "Downloaded") {
        SpokenMessage(
            title = "Connect Audiobookshelf",
            body = "Your Audiobooks and Podcasts come from your Audiobookshelf server.",
            actionLabel = "Connect",
            onAction = connect,
            bottomPadding = bottom
        )
        return
    }
    when (tab) {
        "Continue" -> ContinueBooksTab(vm, player, open, bottom)
        "Library" -> LibraryBooksTab(vm, player, open, bottom)
        "Authors" -> AuthorsTab(vm, player, open, bottom)
        "Series" -> SeriesTab(vm, player, open, bottom)
        "Downloaded" -> DownloadedBooksTab(vm, player, bottom, isVisible)
        "Get" -> GetTab(vm, player, bottom, isVisible)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshable(vm: SpokenViewModel, content: @Composable () -> Unit) {
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        content()
    }
}

@Composable
private fun ContinueBooksTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    val books by vm.continueBooks.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    Refreshable(vm) {
        if (books.isEmpty()) {
            SpokenMessage("Nothing in progress", "Books you start show up here, ready to pick up where you left off.", bottomPadding = bottom)
        } else {
            BookGrid(
                books = books, progress = progress, vm = vm, player = player, bottom = bottom,
                onClick = { vm.playBook(player, it) },
                onLongPress = { open.book(it.itemId) }
            )
        }
    }
}

@Composable
private fun LibraryBooksTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    val books by vm.books.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val error by vm.lastError.collectAsStateWithLifecycle()
    Refreshable(vm) {
        if (books.isEmpty()) {
            SpokenMessage(
                "No audiobooks yet",
                error?.let { "Couldn't reach Audiobookshelf: $it" } ?: "Books in your Audiobookshelf library show up here. Use Get to fetch new ones.",
                actionLabel = "Refresh", onAction = vm::refresh, bottomPadding = bottom
            )
        } else {
            BookGrid(books = books, progress = progress, vm = vm, player = player, bottom = bottom, onClick = { open.book(it.itemId) })
        }
    }
}

@Composable
private fun AuthorsTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    val authors by vm.authors.collectAsStateWithLifecycle()
    Refreshable(vm) {
        if (authors.isEmpty()) {
            SpokenMessage("No authors yet", "Authors of your audiobooks show up here.", bottomPadding = bottom)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(authors, key = { "author_${it.name}" }) { a ->
                    CollectionRow(
                        title = a.name,
                        subtitle = if (a.books.size == 1) "1 book" else "${a.books.size} books",
                        coverUrl = a.books.firstOrNull()?.let { vm.coverUrl(it.itemId) },
                        player = player,
                        onClick = { open.author(a.name) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SeriesTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    val series by vm.series.collectAsStateWithLifecycle()
    Refreshable(vm) {
        if (series.isEmpty()) {
            SpokenMessage("No series yet", "Books that belong to a series are grouped here.", bottomPadding = bottom)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(series, key = { "series_${it.name}" }) { s ->
                    CollectionRow(
                        title = s.name,
                        subtitle = if (s.books.size == 1) "1 book" else "${s.books.size} books",
                        coverUrl = s.books.firstOrNull()?.let { vm.coverUrl(it.itemId) },
                        player = player,
                        onClick = { open.series(s.name) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadedBooksTab(vm: SpokenViewModel, player: PlayerViewModel, bottom: Dp, isVisible: Boolean) {
    val downloads by vm.downloadedBooks.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    DisposableEffect(isVisible) {
        vm.watchDownloads(isVisible)
        onDispose { vm.watchDownloads(false) }
    }
    var toRemove by remember { mutableStateOf<SpokenDownload?>(null) }
    if (downloads.isEmpty()) {
        SpokenMessage(
            "No downloads",
            "Download a book from its page to listen without a connection. Downloads only run on Wi-Fi.",
            bottomPadding = bottom
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(downloads, key = { "dl_${it.key}" }) { d ->
                val p = progress[d.key]
                CollectionRow(
                    title = d.title,
                    subtitle = downloadSubtitle(d, p),
                    coverUrl = vm.coverUrl(d.itemId),
                    player = player,
                    onClick = { if (d.state == DownloadState.DONE) vm.playDownload(player, d) },
                    onLongPress = { toRemove = d }
                )
            }
        }
    }
    toRemove?.let { d ->
        RemoveDownloadDialog(d.title, onConfirm = { vm.removeDownload(d.itemId, d.episodeId); toRemove = null }, onDismiss = { toRemove = null })
    }
}

fun downloadSubtitle(d: SpokenDownload, p: AbsProgress?): String = when (d.state) {
    DownloadState.DONE -> "Downloaded · " + progressText(p, d.durationSec)
    DownloadState.RUNNING -> "Downloading ${(d.fraction * 100).toInt()}%"
    DownloadState.QUEUED -> "Waiting to download"
    DownloadState.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
    DownloadState.FAILED -> "Download failed · long-press to remove"
}

@Composable
fun RemoveDownloadDialog(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove download?", fontFamily = GoogleSansRounded) },
        text = { Text("“$title” will be removed from this phone. It stays on your server.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ───────────────────────────── Get (AudioBook Bay)

@Composable
private fun GetTab(vm: SpokenViewModel, player: PlayerViewModel, bottom: Dp, isVisible: Boolean) {
    val helperConnected by vm.isHelperConnected.collectAsStateWithLifecycle()
    val connectHelper = rememberConnectHelper()
    if (!helperConnected) {
        SpokenMessage(
            title = "Connect the Helper",
            body = "Gets go through your Helper: it finds the book on AudioBook Bay and qBittorrent saves it into your Audiobookshelf library.",
            actionLabel = "Connect",
            onAction = connectHelper,
            bottomPadding = bottom
        )
        return
    }
    DisposableEffect(isVisible) {
        vm.watchGets(isVisible)
        onDispose { vm.watchGets(false) }
    }
    val query by vm.getQuery.collectAsStateWithLifecycle()
    val results by vm.getResults.collectAsStateWithLifecycle()
    val gets by vm.gets.collectAsStateWithLifecycle()
    val getsError by vm.getsError.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<AbbResult?>(null) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        fullWidth("search") {
            SpokenSearchField(
                value = query,
                onValueChange = vm::setGetQuery,
                placeholder = "Search AudioBook Bay",
                onSearch = { vm.searchGets(it) }
            )
        }
        if (gets.isNotEmpty() && results == null) {
            fullWidth("gets_header") { SpokenHeader("Getting") }
            gets.forEach { g -> fullWidth("get_${g.name}") { GetProgressRow(g) } }
        }
        getsError?.takeIf { gets.isEmpty() && results == null }?.let { err ->
            fullWidth("gets_err") {
                Text("Helper: $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        when (val r = results) {
            null -> if (gets.isEmpty()) fullWidth("hint") {
                Text(
                    "Search for a book. Pick a result and choose Get audiobook: it's saved into your Audiobookshelf library, and both phones see it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp)
                )
            }
            is Load.Loading -> fullWidth("loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            is Load.Failed -> fullWidth("failed") {
                Text(r.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(4.dp))
            }
            is Load.Ready -> {
                if (r.value.isEmpty()) fullWidth("none") { Text("No results", modifier = Modifier.padding(4.dp)) }
                items(r.value, key = { "abb_${it.path}" }) { result ->
                    val flow = remember(result.coverUrl) { player.themeStateHolder.getAlbumColorSchemeFlow(result.coverUrl) }
                    AlbumGridItemRedesigned(
                        album = Album(
                            id = stableId(result.path), title = result.title, artist = result.author.ifBlank { "Unknown author" },
                            year = 0, dateAdded = 0, albumArtUriString = result.coverUrl, songCount = 0
                        ),
                        albumColorSchemePairFlow = flow,
                        onClick = { selected = result },
                        subtitleOverride = listOf(result.format, result.bitrate, result.size).filter { it.isNotBlank() }.joinToString(" · ")
                    )
                }
            }
        }
    }
    selected?.let { result ->
        GetResultSheet(result = result, vm = vm, onDismiss = { selected = null })
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun GetProgressRow(g: AbbGet) {
    Card(
        shape = AbsoluteSmoothCornerShape(20.dp, 60),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(g.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { g.percent / 100f }, modifier = Modifier.fillMaxWidth())
            val eta = if (g.percent < 100 && g.etaSeconds in 1..(7 * 86400)) " · ${formatHoursMinutes(g.etaSeconds.toDouble())} left" else ""
            Text("${g.percent}% · ${g.state}$eta", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ───────────────────────────── shared pieces

@Composable
fun BookGrid(
    books: List<AbsBook>,
    progress: Map<String, AbsProgress>,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    bottom: Dp,
    onClick: (AbsBook) -> Unit,
    onLongPress: (AbsBook) -> Unit = {},
    header: (LazyGridScope.() -> Unit)? = null
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        header?.invoke(this)
        items(books, key = { "book_${it.itemId}" }) { book ->
            val cover = vm.coverUrl(book.itemId)
            val flow = remember(cover) { player.themeStateHolder.getAlbumColorSchemeFlow(cover ?: "") }
            val p = progress[book.itemId]
            Column {
                AlbumGridItemRedesigned(
                    album = book.asAlbum(cover),
                    albumColorSchemePairFlow = flow,
                    onClick = { onClick(book) },
                    onLongPress = { onLongPress(book) },
                    subtitleOverride = progressText(p, book.durationSec)
                )
                if (p != null && !p.isFinished && p.fraction > 0f) {
                    Spacer(Modifier.height(6.dp))
                    SpokenProgressLine(p, Modifier.padding(horizontal = 10.dp))
                }
            }
        }
    }
}

@Composable
fun CollectionRow(
    title: String,
    subtitle: String,
    coverUrl: String?,
    player: PlayerViewModel,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {}
) {
    val flow = remember(coverUrl) { player.themeStateHolder.getAlbumColorSchemeFlow(coverUrl ?: "") }
    AlbumListItem(
        album = Album(id = stableId(title), title = title, artist = subtitle, year = 0, dateAdded = 0, albumArtUriString = coverUrl, songCount = 0),
        albumColorSchemePairFlow = flow,
        onClick = onClick,
        onLongPress = onLongPress,
        subtitleOverride = ""
    )
}

/** Search box in the same style as the app's login and search fields. */
@Composable
fun SpokenSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSearch: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = AbsoluteSmoothCornerShape(18.dp, 60),
        placeholder = { Text(placeholder, fontFamily = GoogleSansRounded) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange(""); onSearch("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch(value) }),
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = GoogleSansRounded),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent
        )
    )
}

@Suppress("unused")
@Composable
private fun SmallSpacer() = Row { Spacer(Modifier.size(4.dp)) }

@Suppress("unused")
@Composable
private fun EffectOnce(block: () -> Unit) = LaunchedEffect(Unit) { block() }
