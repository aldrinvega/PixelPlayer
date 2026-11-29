package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.theveloper.pixelplay.data.audiobookshelf.AbsBookDetail
import com.theveloper.pixelplay.data.audiobookshelf.AbsPodcastDetail
import com.theveloper.pixelplay.data.spoken.DownloadState
import com.theveloper.pixelplay.data.spoken.SpokenMedia
import com.theveloper.pixelplay.data.spoken.SpokenRef
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@Composable
private fun DetailTopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledIconButton(
            onClick = onBack,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DetailCover(url: String?, size: Dp = 220.dp) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(size)
            .clip(AbsoluteSmoothCornerShape(28.dp, 60))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    )
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

// ───────────────────────────── Audiobook

@Composable
fun SpokenBookScreen(itemId: String, vm: SpokenViewModel, player: PlayerViewModel, onBack: () -> Unit) {
    LaunchedEffect(itemId) { vm.loadBook(itemId) }
    val state by vm.bookDetail.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DetailTopBar(title = (state as? Load.Ready)?.value?.book?.title ?: "Audiobook", onBack = onBack)
        when (val s = state) {
            is Load.Loading -> Centered { CircularProgressIndicator() }
            is Load.Failed -> Centered { Text(s.message, modifier = Modifier.padding(32.dp), textAlign = TextAlign.Center) }
            is Load.Ready -> BookDetailContent(s.value, vm, player)
        }
    }
}

@Composable
private fun BookDetailContent(detail: AbsBookDetail, vm: SpokenViewModel, player: PlayerViewModel) {
    val book = detail.book
    val progress by vm.progress.collectAsStateWithLifecycle()
    val downloads by vm.downloads.downloads.collectAsStateWithLifecycle()
    val position by player.currentPlaybackPosition.collectAsStateWithLifecycle()
    val playerState by player.stablePlayerState.collectAsStateWithLifecycle()
    val p = progress[book.itemId]
    val download = downloads.firstOrNull { it.itemId == book.itemId && it.episodeId == null }
    val playingRef = SpokenRef.parse(playerState.currentSong?.id)?.takeIf { it.itemId == book.itemId }
    val currentChapter = playingRef?.let { SpokenMedia.chapterAt(detail.chapters, (it.startOffsetMs + position) / 1000.0) } ?: -1
    var expanded by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val bottom = spokenListBottomPadding(player)
    val started = p != null && p.currentTimeSec > 1 && !p.isFinished

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(8.dp))
                DetailCover(vm.coverUrl(book.itemId))
                Spacer(Modifier.height(16.dp))
                Text(book.title, style = MaterialTheme.typography.headlineSmall, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                val meta = listOfNotNull(
                    book.narrator.takeIf { it.isNotBlank() }?.let { "Read by $it" },
                    book.series.firstOrNull(),
                    progressText(p, book.durationSec)
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                if (started) {
                    Spacer(Modifier.height(10.dp))
                    SpokenProgressLine(p, Modifier.padding(horizontal = 32.dp))
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { vm.playBook(player, book) },
                    shape = AbsoluteSmoothCornerShape(18.dp, 60),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Text(if (started) "Resume · ${formatClock(p!!.currentTimeSec)}" else "Play", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { if (download == null) vm.downloadBook(book.itemId) else confirmRemove = true },
                        shape = AbsoluteSmoothCornerShape(18.dp, 60),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(
                            when (download?.state) {
                                null -> "Download"
                                DownloadState.DONE -> "Remove download"
                                DownloadState.RUNNING -> "Downloading ${(download.fraction * 100).toInt()}%"
                                DownloadState.WAITING_FOR_WIFI -> "Waiting for Wi-Fi"
                                DownloadState.QUEUED -> "Queued"
                                DownloadState.FAILED -> "Download failed"
                            },
                            fontFamily = GoogleSansRounded, maxLines = 1
                        )
                    }
                    FilledTonalButton(
                        onClick = { vm.setFinished(book.itemId, null, p?.isFinished != true, book.durationSec) },
                        shape = AbsoluteSmoothCornerShape(18.dp, 60),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(if (p?.isFinished == true) "Finished ✓" else "Mark finished", fontFamily = GoogleSansRounded, maxLines = 1)
                    }
                }
                if (detail.description.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
                    )
                }
            }
        }
        if (detail.chapters.isNotEmpty()) {
            item(key = "chapters_header") { SpokenHeader("Chapters") }
            itemsIndexed(detail.chapters, key = { i, _ -> "chapter_$i" }) { index, chapter ->
                ChapterRow(chapter = chapter, isCurrent = index == currentChapter) {
                    vm.playBook(player, book, atSec = chapter.startSec)
                }
            }
        }
    }
    if (confirmRemove) {
        RemoveDownloadDialog(book.title, onConfirm = { vm.removeDownload(book.itemId, null); confirmRemove = false }, onDismiss = { confirmRemove = false })
    }
}

// ───────────────────────────── Podcast

@Composable
fun SpokenPodcastScreen(itemId: String, vm: SpokenViewModel, player: PlayerViewModel, onBack: () -> Unit) {
    LaunchedEffect(itemId) { vm.loadPodcast(itemId) }
    val state by vm.podcastDetail.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DetailTopBar(title = (state as? Load.Ready)?.value?.podcast?.title ?: "Podcast", onBack = onBack)
        when (val s = state) {
            is Load.Loading -> Centered { CircularProgressIndicator() }
            is Load.Failed -> Centered { Text(s.message, modifier = Modifier.padding(32.dp), textAlign = TextAlign.Center) }
            is Load.Ready -> PodcastDetailContent(s.value, vm, player, onBack)
        }
    }
}

@Composable
private fun PodcastDetailContent(detail: AbsPodcastDetail, vm: SpokenViewModel, player: PlayerViewModel, onBack: () -> Unit) {
    val podcast = detail.podcast
    var expanded by remember { mutableStateOf(false) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    val bottom = spokenListBottomPadding(player)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "header") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(8.dp))
                DetailCover(vm.coverUrl(podcast.itemId), size = 200.dp)
                Spacer(Modifier.height(16.dp))
                Text(podcast.title, style = MaterialTheme.typography.headlineSmall, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (podcast.author.isNotBlank()) Text(podcast.author, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                Text(
                    "${detail.episodes.size} episodes on your server · checked daily, newest 10 kept",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (detail.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        detail.description,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
                    )
                }
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = { confirmUnsubscribe = true },
                    shape = AbsoluteSmoothCornerShape(18.dp, 60),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) { Text("Unsubscribe", fontFamily = GoogleSansRounded) }
            }
        }
        item(key = "episodes_header") { SpokenHeader("Episodes") }
        if (detail.episodes.isEmpty()) {
            item(key = "no_eps") {
                Text("No episodes on the server yet. New ones arrive with the daily check.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            }
        }
        episodeRows(detail.episodes, vm, player, author = podcast.author)
    }
    if (confirmUnsubscribe) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text("Unsubscribe?", fontFamily = GoogleSansRounded) },
            text = { Text("“${podcast.title}” will be removed from your Audiobookshelf podcast library. Downloaded episode files on the server are kept.") },
            confirmButton = {
                TextButton(onClick = { confirmUnsubscribe = false; vm.unsubscribe(podcast.itemId) { onBack() } }) { Text("Unsubscribe") }
            },
            dismissButton = { TextButton(onClick = { confirmUnsubscribe = false }) { Text("Cancel") } }
        )
    }
}

// ───────────────────────────── Author / Series

@Composable
fun SpokenCollectionScreen(kind: String, name: String, vm: SpokenViewModel, player: PlayerViewModel, open: SpokenNavigation, onBack: () -> Unit) {
    val authors by vm.authors.collectAsStateWithLifecycle()
    val series by vm.series.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val books = if (kind == "author") authors.firstOrNull { it.name == name }?.books.orEmpty()
    else series.firstOrNull { it.name == name }?.books.orEmpty()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        DetailTopBar(title = name, onBack = onBack)
        BookGrid(
            books = books, progress = progress, vm = vm, player = player,
            bottom = spokenListBottomPadding(player),
            onClick = { open.book(it.itemId) }
        )
    }
}
