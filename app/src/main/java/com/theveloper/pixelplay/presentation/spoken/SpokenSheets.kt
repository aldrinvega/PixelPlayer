package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.theveloper.pixelplay.data.audiobookshelf.AbsChapter
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.progressKey
import com.theveloper.pixelplay.data.helper.AbbBookInfo
import com.theveloper.pixelplay.data.helper.AbbResult
import com.theveloper.pixelplay.data.podcast.DirectoryShow
import com.theveloper.pixelplay.data.spoken.SpokenMedia
import com.theveloper.pixelplay.data.spoken.SpokenRef
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** Chapters of the Audiobook that is playing. Opened from the player's queue button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersSheet(
    spokenRef: SpokenRef,
    playerViewModel: PlayerViewModel,
    spokenViewModel: SpokenViewModel,
    onDismiss: () -> Unit
) {
    val chapters by produceState<List<AbsChapter>?>(null, spokenRef.itemId) {
        value = spokenViewModel.chaptersFor(spokenRef.itemId)
    }
    val position by playerViewModel.currentPlaybackPosition.collectAsStateWithLifecycle()
    val playerState by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val currentRef = SpokenRef.parse(playerState.currentSong?.id) ?: spokenRef
    val globalSec = (currentRef.startOffsetMs + position) / 1000.0
    val listState = rememberLazyListState()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text(
                "Chapters",
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = GoogleSansRounded,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
            )
            val list = chapters
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Text(
                    if (spokenRef.episodeId != null) "This episode has no chapters." else "This book has no chapters.",
                    modifier = Modifier.padding(4.dp, bottom = 32.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    val current = SpokenMedia.chapterAt(list, globalSec)
                    LaunchedEffect(list.size) { listState.scrollToItem((current - 2).coerceAtLeast(0)) }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.heightIn(max = 520.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(list, key = { i, _ -> "ch_$i" }) { index, chapter ->
                            ChapterRow(
                                chapter = chapter,
                                isCurrent = index == current,
                                onClick = {
                                    spokenViewModel.playChapter(playerViewModel, spokenRef.itemId, chapter)
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChapterRow(chapter: AbsChapter, isCurrent: Boolean, onClick: () -> Unit) {
    val container = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val content = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AbsoluteSmoothCornerShape(18.dp, 60))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            chapter.title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
            color = content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(12.dp))
        Text(formatClock(chapter.startSec), style = MaterialTheme.typography.labelLarge, color = content.copy(alpha = 0.8f))
    }
}

/** Play, Download / Remove download, and Mark finished for one Episode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeActionsSheet(
    episode: AbsEpisode,
    author: String,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    onDismiss: () -> Unit
) {
    val progress by vm.progress.collectAsStateWithLifecycle()
    val downloads by vm.downloads.downloads.collectAsStateWithLifecycle()
    val p = progress[progressKey(episode.itemId, episode.episodeId)]
    val downloaded = downloads.any { it.itemId == episode.itemId && it.episodeId == episode.episodeId }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(episode.title, style = MaterialTheme.typography.titleLarge, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold)
            Text(episodeSubtitle(episode, p), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (episode.description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(episode.description, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            ActionRow(Icons.Rounded.PlayArrow, if (p != null && p.currentTimeSec > 1 && !p.isFinished) "Resume" else "Play") {
                vm.playEpisode(player, episode, author); onDismiss()
            }
            if (downloaded) {
                ActionRow(Icons.Rounded.Delete, "Remove download") { vm.removeDownload(episode.itemId, episode.episodeId); onDismiss() }
            } else {
                ActionRow(Icons.Rounded.Download, "Download (Wi-Fi)") { vm.downloadEpisode(episode, author); onDismiss() }
            }
            if (p?.isFinished == true) {
                ActionRow(Icons.Rounded.RadioButtonUnchecked, "Mark as not finished") {
                    vm.setFinished(episode.itemId, episode.episodeId, false, episode.durationSec); onDismiss()
                }
            } else {
                ActionRow(Icons.Rounded.CheckCircle, "Mark as finished") {
                    vm.setFinished(episode.itemId, episode.episodeId, true, episode.durationSec); onDismiss()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AbsoluteSmoothCornerShape(16.dp, 60))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** An AudioBook Bay result: details from the Helper and the Get audiobook button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GetResultSheet(result: AbbResult, vm: SpokenViewModel, onDismiss: () -> Unit) {
    val info by produceState<Result<AbbBookInfo>?>(null, result.path) { value = vm.getInfo(result.path) }
    var starting by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                AsyncImage(
                    model = result.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(110.dp).clip(AbsoluteSmoothCornerShape(18.dp, 60)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(result.title, style = MaterialTheme.typography.titleLarge, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (result.author.isNotBlank()) Text(result.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            val facts = buildList {
                if (result.format.isNotBlank()) add("Format" to result.format)
                if (result.bitrate.isNotBlank()) add("Bitrate" to result.bitrate)
                if (result.size.isNotBlank()) add("Size" to result.size)
                if (result.language.isNotBlank()) add("Language" to result.language)
                if (result.posted.isNotBlank()) add("Posted" to result.posted)
                info?.getOrNull()?.let { i ->
                    if (i.narrator.isNotBlank()) add("Narrator" to i.narrator)
                    if (i.lengthText.isNotBlank() && i.lengthText != "0") add("Length" to i.lengthText)
                    add("Edition" to if (i.unabridged) "Unabridged" else "Abridged or not stated")
                }
            }
            facts.forEach { (k, v) ->
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
                    Text(v, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (info == null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Reading the book page…", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { starting = true; vm.startGet(result) { onDismiss() } },
                enabled = !starting,
                shape = AbsoluteSmoothCornerShape(18.dp, 60),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(if (starting) "Starting…" else "Get audiobook", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "The Helper hands it to qBittorrent, which saves it into your Audiobookshelf library.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
        }
    }
}

/** A show from the directory: Subscribe adds its free RSS feed to Audiobookshelf. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectoryShowSheet(show: DirectoryShow, vm: SpokenViewModel, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val subscribing by vm.subscribing.collectAsStateWithLifecycle()
    val podcasts by vm.podcasts.collectAsStateWithLifecycle()
    val existing = podcasts.firstOrNull { it.feedUrl.equals(show.feedUrl, ignoreCase = true) }
    val busy = show.feedUrl in subscribing
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                AsyncImage(
                    model = show.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(110.dp).clip(AbsoluteSmoothCornerShape(18.dp, 60)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(show.title, style = MaterialTheme.typography.titleLarge, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(show.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(20.dp))
            if (existing != null) {
                FilledTonalButton(
                    onClick = { onDismiss(); onOpen(existing.itemId) },
                    shape = AbsoluteSmoothCornerShape(18.dp, 60),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("Subscribed · Open", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold) }
            } else {
                Button(
                    onClick = { vm.subscribe(show) { onDismiss() } },
                    enabled = !busy,
                    shape = AbsoluteSmoothCornerShape(18.dp, 60),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text(if (busy) "Subscribing…" else "Subscribe", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold) }
            }
            Text(
                "Your server checks for new episodes every day and keeps the newest 10.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
        }
    }
}
