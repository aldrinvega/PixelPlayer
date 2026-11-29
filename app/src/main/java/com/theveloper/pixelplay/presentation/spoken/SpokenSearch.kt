package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.AbsPodcast
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateToTopLevelSafely
import com.theveloper.pixelplay.presentation.screens.SearchResultSectionHeader
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** Audiobooks and Podcasts matches for the Search screen: the library first, then a way out to Get / Discover. */
data class SpokenSearchResults(
    val books: List<AbsBook>,
    val podcasts: List<AbsPodcast>,
    val episodes: List<AbsEpisode>
) {
    val isEmpty: Boolean get() = books.isEmpty() && podcasts.isEmpty() && episodes.isEmpty()
}

fun SpokenViewModel.searchForScreen(query: String): SpokenSearchResults {
    val (books, rest) = searchLibrary(query)
    return SpokenSearchResults(
        books = books.take(12),
        podcasts = rest.filterIsInstance<AbsPodcast>().take(8),
        episodes = rest.filterIsInstance<AbsEpisode>().take(12)
    )
}

fun LazyListScope.spokenSearchSections(
    query: String,
    results: SpokenSearchResults,
    vm: SpokenViewModel,
    player: PlayerViewModel,
    navController: NavController,
    showAudiobooks: Boolean,
    showPodcasts: Boolean,
    showSoulseek: Boolean = false
) {
    val q = query.trim()
    if (q.length < 2) return
    val open = SpokenNavigation(navController)
    if (showSoulseek) {
        item(key = "spoken_soulseek_row") {
            OpenElsewhereRow("Search Soulseek for “$q”") {
                vm.openSongGet(q)
                navController.navigateToTopLevelSafely(Screen.Library.route)
            }
        }
    }
    if (showAudiobooks) {
        item(key = "spoken_header_books") { SearchResultSectionHeader(title = "Audiobooks") }
        items(results.books, key = { "spoken_book_${it.itemId}" }) { book ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                CollectionRow(
                    title = book.title,
                    subtitle = book.author,
                    coverUrl = vm.coverUrl(book.itemId),
                    player = player,
                    onClick = { open.book(book.itemId) }
                )
            }
        }
        item(key = "spoken_get_row") {
            OpenElsewhereRow("Search AudioBook Bay for “$q”") {
                vm.selectSection(LibrarySection.AUDIOBOOKS)
                vm.setAudiobookTab(AUDIOBOOK_TABS.indexOf("Get"))
                vm.searchGets(q)
                navController.navigateToTopLevelSafely(Screen.Library.route)
            }
        }
    }
    if (showPodcasts) {
        item(key = "spoken_header_podcasts") { SearchResultSectionHeader(title = "Podcasts") }
        items(results.podcasts, key = { "spoken_pod_${it.itemId}" }) { podcast ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                CollectionRow(
                    title = podcast.title,
                    subtitle = podcast.author,
                    coverUrl = vm.coverUrl(podcast.itemId),
                    player = player,
                    onClick = { open.podcast(podcast.itemId) }
                )
            }
        }
        items(results.episodes, key = { "spoken_ep_${it.episodeId}" }) { episode ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { EpisodeRow(episode, vm, player) }
        }
        item(key = "spoken_directory_row") {
            OpenElsewhereRow("Search the podcast directory for “$q”") {
                vm.selectSection(LibrarySection.PODCASTS)
                vm.setPodcastTab(PODCAST_TABS.indexOf("Discover"))
                vm.searchDirectory(q)
                navController.navigateToTopLevelSafely(Screen.Library.route)
            }
        }
    }
}

@Composable
private fun OpenElsewhereRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(AbsoluteSmoothCornerShape(18.dp, 60))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}
