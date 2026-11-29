package com.theveloper.pixelplay.presentation.spoken

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.audiobookshelf.AbsBook
import com.theveloper.pixelplay.data.audiobookshelf.AbsEpisode
import com.theveloper.pixelplay.data.audiobookshelf.AbsPodcast
import com.theveloper.pixelplay.data.audiobookshelf.AbsProgress
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.spoken.SpokenMedia
import com.theveloper.pixelplay.data.spoken.SpokenRef
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.screens.ListExtraBottomGap
import com.theveloper.pixelplay.presentation.screens.TabAnimation
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One SpokenViewModel for the whole activity, so Library, Search, the detail screens and the
 * player all see the same Section, tab and search state.
 */
@Composable
fun spokenViewModel(): SpokenViewModel {
    val owner = (androidx.activity.compose.LocalActivity.current as? androidx.lifecycle.ViewModelStoreOwner)
        ?: androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current!!
    return androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(owner)
}

/**
 * Music | Audiobooks | Podcasts, at the top of Library. Same pill tabs as the library's own
 * tab row, in the secondary colour so the two rows read as different levels.
 */
@Composable
fun LibrarySectionSwitcher(
    selected: LibrarySection,
    onSelect: (LibrarySection) -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = LibrarySection.entries
    val selectedIndex = sections.indexOf(selected)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sections.forEachIndexed { index, section ->
            TabAnimation(
                index = index,
                title = section.name,
                selectedIndex = selectedIndex,
                selectedColor = MaterialTheme.colorScheme.secondary,
                onSelectedColor = MaterialTheme.colorScheme.onSecondary,
                unselectedColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = { onSelect(section) }
            ) {
                Text(
                    text = sectionLabel(section),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (index == selectedIndex) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

fun sectionLabel(section: LibrarySection): String = when (section) {
    LibrarySection.MUSIC -> "Music"
    LibrarySection.AUDIOBOOKS -> "Audiobooks"
    LibrarySection.PODCASTS -> "Podcasts"
}

/** Space under lists so the last row clears the nav bar and the mini player. */
@Composable
fun spokenListBottomPadding(playerViewModel: PlayerViewModel): Dp {
    val navBarCompactMode by playerViewModel.navBarCompactMode.collectAsStateWithLifecycle()
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return resolveNavBarOccupiedHeight(inset, navBarCompactMode) + MiniPlayerHeight + ListExtraBottomGap + 4.dp
}

/** A stable negative id so book "albums" never collide with real albums. */
fun stableId(key: String): Long = -(key.hashCode().toLong() and 0x7fffffffL) - 1_000_000L

fun AbsBook.asAlbum(coverUrl: String?): Album = Album(
    id = stableId(itemId),
    title = title,
    artist = author.ifBlank { "Unknown author" },
    year = 0,
    dateAdded = addedAt,
    albumArtUriString = coverUrl,
    songCount = 0
)

fun AbsPodcast.asAlbum(coverUrl: String?): Album = Album(
    id = stableId(itemId),
    title = title,
    artist = author.ifBlank { "Podcast" },
    year = 0,
    dateAdded = addedAt,
    albumArtUriString = coverUrl,
    songCount = episodeCount
)

/** An Episode shaped as a list row; same id as its queue item so the playing row lights up. */
fun AbsEpisode.asRow(coverUrl: String?, progress: AbsProgress?): Song {
    val queueSong = SpokenMedia.episodeSong(this, "", coverUrl, null)
    val subtitle = episodeSubtitle(this, progress)
    return (queueSong ?: Song(
        id = SpokenRef(itemId, episodeId, 0, (durationSec * 1000).toLong(), "none").encode(),
        title = title, artist = subtitle, artistId = -1, album = podcastTitle, albumId = SpokenMedia.SPOKEN_ALBUM_ID,
        path = "", contentUriString = "", albumArtUriString = coverUrl, duration = (durationSec * 1000).toLong(),
        mimeType = null, bitrate = null, sampleRate = null
    )).copy(artist = subtitle, artists = emptyList())
}

fun episodeSubtitle(e: AbsEpisode, p: AbsProgress?): String {
    val parts = mutableListOf<String>()
    if (e.podcastTitle.isNotBlank()) parts += e.podcastTitle
    if (e.publishedAt > 0) parts += SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(e.publishedAt))
    parts += progressText(p, e.durationSec)
    return parts.joinToString(" · ")
}

/** "3 h 20 min", "12 min left", or "Finished". */
fun progressText(p: AbsProgress?, durationSec: Double): String = when {
    p?.isFinished == true -> "Finished"
    p != null && p.currentTimeSec > 1 && durationSec > 0 -> "${formatHoursMinutes(durationSec - p.currentTimeSec)} left"
    else -> formatHoursMinutes(durationSec)
}

fun formatHoursMinutes(seconds: Double): String {
    val total = (seconds / 60).toInt().coerceAtLeast(0)
    val h = total / 60
    val m = total % 60
    return when {
        h > 0 && m > 0 -> "$h h $m min"
        h > 0 -> "$h h"
        else -> "$m min"
    }
}

fun formatClock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
}

/** Thin progress line shown under an in-progress book. */
@Composable
fun SpokenProgressLine(progress: AbsProgress?, modifier: Modifier = Modifier) {
    if (progress == null || progress.isFinished || progress.fraction <= 0f) return
    LinearProgressIndicator(
        progress = { progress.fraction },
        modifier = modifier.fillMaxWidth().height(4.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    )
}

/** Full-tab message with an optional action, in the style of the library's empty states. */
@Composable
fun SpokenMessage(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    bottomPadding: Dp = 0.dp
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.rounded_library_music_24),
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = GoogleSansRounded,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null) {
                Spacer(Modifier.height(6.dp))
                Button(onClick = onAction) { Text(actionLabel, fontFamily = GoogleSansRounded) }
            }
        }
    }
}

/** Section header used inside tabs (Discover, search results). */
@Composable
fun SpokenHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontFamily = GoogleSansRounded,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)
    )
}

val SpokenGridPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp)
