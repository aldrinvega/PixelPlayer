package com.theveloper.pixelplay.presentation.spoken

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.TabAnimation
import com.theveloper.pixelplay.presentation.spoken.auth.AudiobookshelfLoginActivity
import com.theveloper.pixelplay.presentation.spoken.auth.HelperLoginActivity
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.LocalPixelPlayDarkTheme
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

val AUDIOBOOK_TABS = listOf("Continue", "Library", "Authors", "Series", "Downloaded", "Get")
val PODCAST_TABS = listOf("Continue", "Podcasts", "Latest", "Downloaded", "Discover")

/**
 * The Audiobooks and Podcasts Sections of Library, built from the same parts as the Music
 * library: header, section switcher, pill tab row, rounded surface and pager.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpokenLibraryScreen(
    section: LibrarySection,
    navController: NavController,
    playerViewModel: PlayerViewModel,
    spokenViewModel: SpokenViewModel,
    sectionSwitcher: @Composable () -> Unit
) {
    val tabs = if (section == LibrarySection.AUDIOBOOKS) AUDIOBOOK_TABS else PODCAST_TABS
    val savedTab by (if (section == LibrarySection.AUDIOBOOKS) spokenViewModel.audiobookTab else spokenViewModel.podcastTab)
        .collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = savedTab.coerceIn(0, tabs.lastIndex)) { tabs.size }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState, section) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (section == LibrarySection.AUDIOBOOKS) spokenViewModel.setAudiobookTab(page) else spokenViewModel.setPodcastTab(page)
        }
    }

    val dark = LocalPixelPlayDarkTheme.current
    val gradientColors = if (dark) {
        listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), Color.Transparent)
    } else {
        listOf(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f), Color.Transparent)
    }
    val gradientBrush = remember(gradientColors) { Brush.verticalGradient(gradientColors) }
    val headerContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)

    Scaffold(
        modifier = Modifier.background(brush = gradientBrush),
        topBar = {
            Column(modifier = Modifier.background(headerContainerColor)) {
                TopAppBar(
                    title = {
                        Text(
                            modifier = Modifier.padding(start = 8.dp),
                            text = stringResource(R.string.library_screen_title),
                            fontFamily = GoogleSansRounded,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 40.sp,
                            letterSpacing = 1.sp
                        )
                    },
                    actions = {
                        FilledIconButton(
                            modifier = Modifier.padding(end = 14.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            onClick = { navController.navigateSafely(Screen.Settings.route) }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rounded_settings_24),
                                contentDescription = stringResource(R.string.library_cd_open_settings)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
                sectionSwitcher()
                PrimaryScrollableTabRow(
                    selectedTabIndex = pagerState.currentPage,
                    containerColor = Color.Transparent,
                    edgePadding = 12.dp,
                    indicator = {},
                    divider = {}
                ) {
                    tabs.forEachIndexed { index, title ->
                        TabAnimation(
                            index = index,
                            title = title,
                            selectedIndex = pagerState.currentPage,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } }
                        ) {
                            Text(
                                text = title.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (pagerState.currentPage == index) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(top = innerPadding.calculateTopPadding())
                .fillMaxSize()
                .background(headerContainerColor)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
                shape = AbsoluteSmoothCornerShape(
                    cornerRadiusTL = 34.dp, smoothnessAsPercentBL = 60,
                    cornerRadiusBL = 0.dp, smoothnessAsPercentBR = 60,
                    cornerRadiusBR = 0.dp, smoothnessAsPercentTR = 60,
                    cornerRadiusTR = 34.dp, smoothnessAsPercentTL = 60
                )
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 0,
                    key = { "${section.name}_$it" }
                ) { page ->
                    val open = SpokenNavigation(navController)
                    if (section == LibrarySection.AUDIOBOOKS) {
                        AudiobookTab(page, spokenViewModel, playerViewModel, open, isVisible = pagerState.currentPage == page)
                    } else {
                        PodcastTab(page, spokenViewModel, playerViewModel, open, isVisible = pagerState.currentPage == page)
                    }
                }
            }
        }
    }
}

/** Where the Section tabs can go. */
class SpokenNavigation(private val navController: NavController) {
    fun book(itemId: String) = navController.navigateSafely(Screen.SpokenBook.createRoute(itemId))
    fun podcast(itemId: String) = navController.navigateSafely(Screen.SpokenPodcast.createRoute(itemId))
    fun author(name: String) = navController.navigateSafely(Screen.SpokenCollection.createRoute("author", name))
    fun series(name: String) = navController.navigateSafely(Screen.SpokenCollection.createRoute("series", name))
}

@Composable
fun rememberConnectAudiobookshelf(): () -> Unit {
    val context = LocalContext.current
    return remember(context) { { context.startActivity(Intent(context, AudiobookshelfLoginActivity::class.java)) } }
}

@Composable
fun rememberConnectHelper(): () -> Unit {
    val context = LocalContext.current
    return remember(context) { { context.startActivity(Intent(context, HelperLoginActivity::class.java)) } }
}
