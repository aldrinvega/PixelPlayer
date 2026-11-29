package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.progressKey
import com.theveloper.pixelplay.data.podcast.DirectoryShow
import com.theveloper.pixelplay.data.spoken.DownloadState
import com.theveloper.pixelplay.data.spoken.SpokenDownload
import com.theveloper.pixelplay.presentation.components.subcomps.EnhancedSongListItem
import com.theveloper.pixelplay.presentation.screens.AlbumGridItemRedesigned
import com.theveloper.pixelplay.presentation.screens.TabAnimation
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel

@Composable
fun PodcastTab(
    page: Int,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    open: SpokenNavigation,
    isVisible: Boolean
) {
    val loggedIn by vm.isLoggedIn.collectAsStateWithLifecycle()
    val bottom = spokenListBottomPadding(player)
    val connect = rememberConnectAudiobookshelf()
    val tab = PODCAST_TABS[page]
    if (!loggedIn && tab != "Downloaded") {
        SpokenMessage(
            title = "Connect Audiobookshelf",
            body = "Podcasts you subscribe to live in your Audiobookshelf server, so every device stays in sync.",
            actionLabel = "Connect",
            onAction = connect,
            bottomPadding = bottom
        )
        return
    }
    when (tab) {
        "Continue" -> EpisodesTab(vm, player, bottom, continueList = true)
        "Podcasts" -> SubscribedTab(vm, player, open, bottom)
        "Latest" -> EpisodesTab(vm, player, bottom, continueList = false)
        "Downloaded" -> DownloadedEpisodesTab(vm, player, bottom, isVisible)
        "Discover" -> DiscoverTab(vm, player, open, bottom)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodesTab(vm: SpokenViewModel, player: PlayerViewModel, bottom: Dp, continueList: Boolean) {
    val episodes by (if (continueList) vm.continueEpisodes else vm.latestEpisodes).collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        if (episodes.isEmpty()) {
            if (continueList) SpokenMessage("Nothing in progress", "Episodes you start show up here.", bottomPadding = bottom)
            else SpokenMessage("No episodes yet", "New episodes of the podcasts you subscribe to show up here. Find shows in Discover.", bottomPadding = bottom)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                episodeRows(episodes, vm, player)
            }
        }
    }
}

/** Episode rows in the app's song-row style, with an actions sheet behind the ⋮ button. */
fun LazyListScope.episodeRows(episodes: List<AbsEpisode>, vm: SpokenViewModel, player: PlayerViewModel, author: String = "") {
    items(episodes, key = { "ep_${it.episodeId}" }) { episode ->
        EpisodeRow(episode, vm, player, author)
    }
}

@Composable
fun EpisodeRow(episode: AbsEpisode, vm: SpokenViewModel, player: PlayerViewModel, author: String = "") {
    val progress by vm.progress.collectAsStateWithLifecycle()
    val playerState by player.stablePlayerState.collectAsStateWithLifecycle()
    var showActions by remember { mutableStateOf(false) }
    val p = progress[progressKey(episode.itemId, episode.episodeId)]
    val row = remember(episode, p) { episode.asRow(vm.coverUrl(episode.itemId), p) }
    val isCurrent = playerState.currentSong?.id == row.id
    EnhancedSongListItem(
        song = row,
        isPlaying = isCurrent && playerState.isPlaying,
        isCurrentSong = isCurrent,
        onMoreOptionsClick = { showActions = true },
        onClick = { vm.playEpisode(player, episode, author) }
    )
    if (showActions) {
        EpisodeActionsSheet(episode = episode, author = author, vm = vm, player = player, onDismiss = { showActions = false })
    }
}

@Composable
private fun SubscribedTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    val podcasts by vm.podcasts.collectAsStateWithLifecycle()
    if (podcasts.isEmpty()) {
        SpokenMessage("No podcasts yet", "Find shows in Discover and subscribe. Your server fetches new episodes every day.", bottomPadding = bottom)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(podcasts, key = { "pod_${it.itemId}" }) { podcast ->
            val cover = vm.coverUrl(podcast.itemId)
            val flow = remember(cover) { player.themeStateHolder.getAlbumColorSchemeFlow(cover ?: "") }
            AlbumGridItemRedesigned(
                album = podcast.asAlbum(cover),
                albumColorSchemePairFlow = flow,
                onClick = { open.podcast(podcast.itemId) },
                subtitleOverride = if (podcast.episodeCount == 1) "1 episode" else "${podcast.episodeCount} episodes"
            )
        }
    }
}

@Composable
private fun DownloadedEpisodesTab(vm: SpokenViewModel, player: PlayerViewModel, bottom: Dp, isVisible: Boolean) {
    val downloads by vm.downloadedEpisodes.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    DisposableEffect(isVisible) {
        vm.watchDownloads(isVisible)
        onDispose { vm.watchDownloads(false) }
    }
    var toRemove by remember { mutableStateOf<SpokenDownload?>(null) }
    if (downloads.isEmpty()) {
        SpokenMessage("No downloads", "Download an episode from its ⋮ menu to listen without a connection. Downloads only run on Wi-Fi.", bottomPadding = bottom)
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(downloads, key = { "dle_${it.key}" }) { d ->
                CollectionRow(
                    title = d.title,
                    subtitle = listOf(d.podcastTitle, downloadSubtitle(d, progress[d.key])).filter { it.isNotBlank() }.joinToString(" · "),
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

// ───────────────────────────── Discover

@Composable
private fun DiscoverTab(vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, bottom: Dp) {
    LaunchedEffect(Unit) { vm.loadDiscover() }
    val query by vm.directoryQuery.collectAsStateWithLifecycle()
    val results by vm.directoryResults.collectAsStateWithLifecycle()
    val suggested by vm.suggested.collectAsStateWithLifecycle()
    val top by vm.top.collectAsStateWithLifecycle()
    val genre by vm.selectedGenre.collectAsStateWithLifecycle()
    var text by remember(query) { mutableStateOf(query) }
    var selected by remember { mutableStateOf<DirectoryShow?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "search") {
            SpokenSearchField(value = text, onValueChange = { text = it }, placeholder = "Search the podcast directory", onSearch = vm::searchDirectory)
        }
        val r = results
        if (r != null) {
            item(key = "results_header") { SpokenHeader("Results") }
            showList("res", r, vm, player) { selected = it }
        } else {
            item(key = "suggested_header") { SpokenHeader("Suggested for you") }
            showList("sug", suggested, vm, player) { selected = it }
            item(key = "top_header") { SpokenHeader("Top in the Philippines") }
            item(key = "genres") {
                val all = listOf<Pair<String, String?>>("All" to null) + vm.directoryGenres.map { it.first to it.second }
                val selectedIndex = all.indexOfFirst { it.second == genre }.coerceAtLeast(0)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    all.forEachIndexed { index, (label, id) ->
                        TabAnimation(index = index, title = label, selectedIndex = selectedIndex, onClick = { vm.selectGenre(id) }) {
                            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (index == selectedIndex) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
            showList("top", top, vm, player) { selected = it }
        }
    }
    selected?.let { show ->
        DirectoryShowSheet(show = show, vm = vm, onOpen = { open.podcast(it) }, onDismiss = { selected = null })
    }
}

private fun LazyListScope.showList(
    prefix: String,
    load: Load<List<DirectoryShow>>,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    onClick: (DirectoryShow) -> Unit
) {
    when (load) {
        is Load.Loading -> item(key = "${prefix}_loading") {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        is Load.Failed -> item(key = "${prefix}_failed") {
            Text(load.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(4.dp))
        }
        is Load.Ready -> {
            if (load.value.isEmpty()) item(key = "${prefix}_empty") { Text("Nothing found", modifier = Modifier.padding(4.dp)) }
            items(load.value, key = { "${prefix}_${it.feedUrl}" }) { show ->
                val subscribed = vm.isSubscribed(show.feedUrl) != null
                CollectionRow(
                    title = show.title,
                    subtitle = if (subscribed) "Subscribed · ${show.author}" else show.author,
                    coverUrl = show.artworkUrl,
                    player = player,
                    onClick = { onClick(show) }
                )
            }
        }
    }
}
