package com.arslan.drivebox.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.data.local.MediaWithDetails
import com.arslan.drivebox.ui.components.ContinueWatchingCard
import com.arslan.drivebox.ui.components.PosterMediaCard
import com.arslan.drivebox.ui.components.SectionHeader
import com.arslan.drivebox.ui.components.fallbackPosterGradient
import com.arslan.drivebox.ui.theme.DriveBoxColors
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    container: AppContainer,
    onMediaClick: (String) -> Unit,
    onPlayClick: (String) -> Unit,
    onOpenDriveBrowser: () -> Unit,
    onOpenLibrary: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val movies by container.mediaRepository.observeMovies().collectAsState(initial = emptyList())
    val episodes by container.mediaRepository.observeEpisodes().collectAsState(initial = emptyList())
    val continueWatching by container.mediaRepository.observeContinueWatching().collectAsState(initial = emptyList())
    val favorites by container.mediaRepository.observeFavorites().collectAsState(initial = emptyList())
    val scanStatus by container.mediaRepository.scanStatus.collectAsState()
    val prefs by container.preferencesStore.preferencesFlow.collectAsState(initial = null)
    var initialSyncTriggered by remember { mutableStateOf(false) }

    // Automatically scan Drive once signed in (works with or without TMDB Key)
    LaunchedEffect(Unit) {
        if (!initialSyncTriggered && container.authManager.isSignedIn()) {
            initialSyncTriggered = true
            container.mediaRepository.syncDriveLibrary()
        }
    }

    val uniqueShows = remember(episodes) {
        episodes.distinctBy { it.item.showTmdbId ?: (it.item.showTitle ?: it.item.title) }
    }

    // Deduplicated catalog (movies + unique TV shows) for VidHub-style carousels
    val catalog = remember(movies, uniqueShows) {
        (movies + uniqueShows).sortedByDescending { it.item.addedAt }
    }

    val featuredList = remember(catalog) {
        val withBackdrops = catalog.filter { !it.item.backdropUrl.isNullOrBlank() }
        (if (withBackdrops.isNotEmpty()) withBackdrops else catalog)
            .sortedByDescending { it.item.rating ?: 0.0 }
            .take(5)
    }

    val topRated = remember(catalog) {
        catalog.filter { (it.item.rating ?: 0.0) >= 6.5 }
            .sortedByDescending { it.item.rating ?: 0.0 }
            .take(15)
    }

    // VidHub-like automatic TMDB Genre shelves (only rendered when TMDB genres exist)
    val genreShelves = remember(catalog) {
        val byGenre = linkedMapOf<String, MutableList<MediaWithDetails>>()
        catalog.forEach { media ->
            media.item.genres
                ?.split("•", ",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.forEach { genre ->
                    byGenre.getOrPut(genre) { mutableListOf() }.add(media)
                }
        }
        byGenre.entries
            .filter { it.value.size >= 2 }
            .sortedByDescending { it.value.size }
            .take(3)
            .map { it.key to it.value.take(15) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Top Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "DriveBox",
                        color = DriveBoxColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = prefs?.signedInEmail ?: "Google Drive",
                        color = DriveBoxColors.TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                IconButton(
                    onClick = { scope.launch { container.mediaRepository.syncDriveLibrary() } },
                    enabled = !scanStatus.isScanning
                ) {
                    if (scanStatus.isScanning) {
                        CircularProgressIndicator(
                            color = DriveBoxColors.Primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Sync Drive",
                            tint = DriveBoxColors.TextPrimary
                        )
                    }
                }
            }
        }

        // Sync Status Banner
        if (scanStatus.isScanning || scanStatus.error != null) {
            item {
                val isError = scanStatus.error != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isError) DriveBoxColors.Danger.copy(alpha = 0.14f)
                            else DriveBoxColors.Primary.copy(alpha = 0.14f)
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (scanStatus.isScanning) {
                        CircularProgressIndicator(
                            color = DriveBoxColors.Primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = scanStatus.error ?: scanStatus.message,
                        color = if (isError) Color(0xFFFFB4BE) else DriveBoxColors.TextPrimary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // VidHub-style Swipeable Hero Backdrop Pager or Empty State
        if (featuredList.isNotEmpty()) {
            item {
                HeroBackdropCarousel(
                    items = featuredList,
                    onPlayClick = onPlayClick,
                    onDetailsClick = onMediaClick
                )
            }
        } else {
            item {
                EmptyHomeCard(
                    onBrowseDrive = onOpenDriveBrowser,
                    onSyncNow = { scope.launch { container.mediaRepository.syncDriveLibrary(forceFullScan = true) } }
                )
            }
        }

        // Continue Watching
        if (continueWatching.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Continue Watching")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(continueWatching, key = { it.item.id }) { media ->
                            ContinueWatchingCard(
                                media = media,
                                onPlayClick = { onPlayClick(media.item.id) },
                                onCardClick = { onMediaClick(media.item.id) }
                            )
                        }
                    }
                }
            }
        }

        // Recently Added (ensures every video is showcased whether TMDB Key is present or not)
        if (catalog.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Recently Added",
                        actionLabel = "All",
                        onActionClick = onOpenLibrary
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(catalog.take(15), key = { "recent_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }

        // Movies Shelf
        if (movies.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Movies",
                        actionLabel = "See All",
                        onActionClick = onOpenLibrary
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(movies.take(15), key = { "movie_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }

        // TV Shows Shelf
        if (uniqueShows.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "TV Shows",
                        actionLabel = "See All",
                        onActionClick = onOpenLibrary
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uniqueShows.take(15), key = { "tv_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }

        // TMDB Top Rated Shelf
        if (topRated.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Top Rated")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(topRated, key = { "top_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }

        // Dynamic TMDB Genre Shelves (VidHub-like categorization)
        genreShelves.forEach { (genreName, genreItems) ->
            item(key = "genre_$genreName") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = genreName)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(genreItems, key = { "${genreName}_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }

        // Favorites Shelf
        if (favorites.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Favorites")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(favorites, key = { "fav_${it.item.id}" }) { media ->
                            PosterMediaCard(
                                media = media,
                                onClick = { onMediaClick(media.item.id) },
                                modifier = Modifier.width(124.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBackdropCarousel(
    items: List<MediaWithDetails>,
    onPlayClick: (String) -> Unit,
    onDetailsClick: (String) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { items.size })

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val media = items[page]
            FeaturedHeroCard(
                media = media,
                onPlayClick = { onPlayClick(media.item.id) },
                onDetailsClick = { onDetailsClick(media.item.id) }
            )
        }

        if (items.size > 1) {
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(items.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) DriveBoxColors.Primary else DriveBoxColors.CardBorder)
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturedHeroCard(
    media: MediaWithDetails,
    onPlayClick: () -> Unit,
    onDetailsClick: () -> Unit
) {
    val item = media.item
    val best = media.bestVersion

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(270.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(fallbackPosterGradient(item.title)))
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onDetailsClick)
    ) {
        if (!item.backdropUrl.isNullOrBlank() || !item.posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = item.backdropUrl ?: item.posterUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x18090B10), Color(0x88090B10), Color(0xF2090B10))
                    )
                )
        )

        // Top-right TMDB Rating + Quality pills
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            best?.qualityLabel?.let { q ->
                HeroBadgePill(text = q, accent = DriveBoxColors.Primary)
            }
            best?.hdrTag?.let { hdr ->
                HeroBadgePill(text = hdr, accent = DriveBoxColors.Secondary)
            }
            item.rating?.takeIf { it > 0.0 }?.let { r ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xCC090B10))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = DriveBoxColors.AccentGold,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = String.format("%.1f", r),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(18.dp)
        ) {
            val metaLine = listOfNotNull(
                item.year?.toString(),
                item.runtimeMinutes?.let { "${it}m" },
                item.genres?.split("•")?.take(2)?.joinToString(" • ") { it.trim() }
            ).joinToString("  •  ")

            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    color = DriveBoxColors.Primary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
            }

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val blurb = item.tagline?.takeIf { it.isNotBlank() } ?: item.overview
            blurb?.takeIf { it.isNotBlank() }?.let { text ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = text,
                    color = DriveBoxColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPlayClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DriveBoxColors.Primary)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Play", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onDetailsClick,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Details", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun HeroBadgePill(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC090B10))
            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun EmptyHomeCard(
    onBrowseDrive: () -> Unit,
    onSyncNow: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(DriveBoxColors.Surface)
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.FolderOpen,
            contentDescription = null,
            tint = DriveBoxColors.Primary,
            modifier = Modifier.size(46.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "No videos synced yet",
            color = DriveBoxColors.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onSyncNow) {
                Text("Scan Drive")
            }
            OutlinedButton(onClick = onBrowseDrive) {
                Text("Browse Folders")
            }
        }
    }
}
