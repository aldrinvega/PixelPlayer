package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.data.helper.LibrarianAnswer
import com.theveloper.pixelplay.data.helper.SongDownload
import com.theveloper.pixelplay.data.helper.SongResult
import com.theveloper.pixelplay.presentation.screens.TabAnimation
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/**
 * Music's Get page: find a song on Soulseek (plain search, or Ask the AI librarian) and have the
 * Helper fetch it into Navidrome's music folder. New songs reach the app with the next sync.
 */
@Composable
fun MusicGetPage(vm: SpokenViewModel, player: PlayerViewModel) {
    val bottom = spokenListBottomPadding(player)
    val helperConnected by vm.isHelperConnected.collectAsStateWithLifecycle()
    val connectHelper = rememberConnectHelper()
    if (!helperConnected) {
        SpokenMessage(
            title = "Connect the Helper",
            body = "Gets go through your Helper: it finds the song on Soulseek, and it lands in your Navidrome library.",
            actionLabel = "Connect",
            onAction = connectHelper,
            bottomPadding = bottom
        )
        return
    }
    DisposableEffect(Unit) {
        vm.watchSongDownloads(true)
        onDispose { vm.watchSongDownloads(false) }
    }
    val mode by vm.songMode.collectAsStateWithLifecycle()
    val query by vm.songQuery.collectAsStateWithLifecycle()
    val results by vm.songResults.collectAsStateWithLifecycle()
    val answer by vm.librarian.collectAsStateWithLifecycle()
    val downloads by vm.songDownloads.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<SongResult?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "mode") {
            val modes = listOf("search" to "Search", "ask" to "Ask the librarian")
            // Same as the genre chips in Discover: a scrolling row keeps the pills at their own width.
            Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())) {
                modes.forEachIndexed { index, (key, label) ->
                    TabAnimation(
                        index = index,
                        title = label,
                        selectedIndex = modes.indexOfFirst { it.first == mode },
                        selectedColor = MaterialTheme.colorScheme.secondary,
                        onSelectedColor = MaterialTheme.colorScheme.onSecondary,
                        unselectedColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = { vm.setSongMode(key) }
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (key == mode) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
        item(key = "field") {
            SpokenSearchField(
                value = query,
                onValueChange = vm::setSongQuery,
                placeholder = if (mode == "ask") "e.g. Strangelove by Depeche Mode, the album version" else "Search Soulseek",
                onSearch = { vm.submitSong(it) }
            )
        }

        if (mode == "ask") {
            when (val a = answer) {
                null -> item(key = "ask_hint") {
                    Hint("Describe the song. The librarian searches Soulseek, picks the best file and tells you why. Nothing downloads until you choose Get.")
                }
                is Load.Loading -> item(key = "ask_loading") { Working("The librarian is looking…") }
                is Load.Failed -> item(key = "ask_failed") { Text(a.message, color = MaterialTheme.colorScheme.error) }
                is Load.Ready -> {
                    item(key = "ask_answer") { LibrarianCard(a.value) { selected = it } }
                    val others = a.value.candidates.filter { it.file != a.value.choice?.file }.take(8)
                    if (others.isNotEmpty()) {
                        item(key = "ask_others") { SpokenHeader("Other files") }
                        items(others, key = { "cand_${it.user}_${it.file}" }) { r -> SongResultRow(r) { selected = r } }
                    }
                }
            }
        } else {
            when (val r = results) {
                null -> if (downloads.isEmpty()) item(key = "search_hint") {
                    Hint("Search for a song or album. Pick a result to get the song or its whole album; it lands in your Navidrome library and shows up in Music a minute or two after it finishes.")
                }
                is Load.Loading -> item(key = "search_loading") { Working("Searching Soulseek…") }
                is Load.Failed -> item(key = "search_failed") { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is Load.Ready -> {
                    if (r.value.results.isEmpty()) {
                        item(key = "none") { Hint(if (r.value.done) "No good files found. Try fewer words." else "Still searching…") }
                    } else {
                        item(key = "results_header") {
                            SpokenHeader(if (r.value.done) "Results" else "Results (still searching…)")
                        }
                    }
                    items(r.value.results, key = { "res_${it.user}_${it.file}" }) { res -> SongResultRow(res) { selected = res } }
                }
            }
        }

        if (downloads.isNotEmpty()) {
            item(key = "getting_header") { SpokenHeader("Getting") }
            items(downloads.take(15), key = { "dl_${it.name}_${it.at}" }) { d -> SongDownloadRow(d) }
        }
    }

    selected?.let { r -> SongResultSheet(result = r, vm = vm, onDismiss = { selected = null }) }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
}

@Composable
private fun Working(text: String) {
    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun resultSubtitle(r: SongResult): String = buildList {
    if (r.quality.isNotBlank()) add(r.quality)
    if (r.size > 0) add("%.1f MB".format(r.size / 1_048_576.0))
    if (r.folderFiles > 1) add("album of ${r.folderFiles}")
    add(if (r.freeSlot) "ready now" else "queued by sharer")
}.joinToString(" · ")

@Composable
private fun SongResultRow(r: SongResult, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AbsoluteSmoothCornerShape(18.dp, 60))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(44.dp).clip(AbsoluteSmoothCornerShape(12.dp, 60)).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(r.folderName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(resultSubtitle(r), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LibrarianCard(a: LibrarianAnswer, onOpen: (SongResult) -> Unit) {
    Card(
        shape = AbsoluteSmoothCornerShape(22.dp, 60),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("The librarian picked", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            val c = a.choice
            if (c == null) {
                Text("Nothing good enough. ${a.why}", color = MaterialTheme.colorScheme.onPrimaryContainer)
            } else {
                Text(c.name, style = MaterialTheme.typography.titleMedium, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(resultSubtitle(c), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (a.why.isNotBlank()) Text("Why: ${a.why}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(Modifier.height(4.dp))
                Button(onClick = { onOpen(c) }, shape = AbsoluteSmoothCornerShape(16.dp, 60)) {
                    Text("Choose", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SongDownloadRow(d: SongDownload) {
    Card(
        shape = AbsoluteSmoothCornerShape(20.dp, 60),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(progress = { d.percent / 100f }, modifier = Modifier.fillMaxWidth())
            val label = when {
                d.isFinished && d.succeeded -> "Done · appears in Music after the next sync"
                d.isFinished -> "Failed · ${d.state.substringAfter(", ")}"
                d.state.contains("Queued") -> "Queued by the sharer"
                else -> "${d.percent}%"
            }
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Get song / Get album for one Soulseek file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongResultSheet(result: SongResult, vm: SpokenViewModel, onDismiss: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(result.name, style = MaterialTheme.typography.titleLarge, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold)
            Text(result.folderName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(resultSubtitle(result), style = MaterialTheme.typography.bodySmall)
            if (result.lengthSec > 0) Text("Length ${formatClock(result.lengthSec.toDouble())}", style = MaterialTheme.typography.bodySmall)
            Text("Shared by ${result.user}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { busy = true; vm.getSong(result, album = false) { onDismiss() } },
                enabled = !busy,
                shape = AbsoluteSmoothCornerShape(18.dp, 60),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Get song", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold) }
            if (result.folderFiles > 1) {
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = { busy = true; vm.getSong(result, album = true) { onDismiss() } },
                    enabled = !busy,
                    shape = AbsoluteSmoothCornerShape(18.dp, 60),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) { Text("Get album (${result.folderFiles})", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold) }
            }
            Text(
                "It's saved into your Navidrome library, tagged with cover art, and shows up in Music a minute or two after it finishes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )
        }
    }
}

@Suppress("unused")
private val unusedDp: Dp = 0.dp
