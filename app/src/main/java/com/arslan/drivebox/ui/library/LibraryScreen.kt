package com.arslan.drivebox.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.domain.model.MediaType
import com.arslan.drivebox.ui.components.PosterMediaCard
import com.arslan.drivebox.ui.theme.DriveBoxColors

private enum class LibraryFilter(val label: String) {
    ALL("All"),
    MOVIES("Movies"),
    TV_SHOWS("TV Shows"),
    FAVORITES("Favorites"),
    OFFLINE("Offline")
}

private enum class LibrarySort(val label: String) {
    RECENT("Recent"),
    TITLE("A–Z"),
    RATING("Top Rated"),
    YEAR("Year")
}

@Composable
fun LibraryScreen(
    container: AppContainer,
    onMediaClick: (String) -> Unit
) {
    val allMedia by container.mediaRepository.observeAllMedia().collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var sort by remember { mutableStateOf(LibrarySort.RECENT) }

    val filtered = remember(allMedia, query, filter, sort) {
        val base = when (filter) {
            LibraryFilter.ALL -> allMedia
            LibraryFilter.MOVIES -> allMedia.filter { it.item.mediaType == MediaType.MOVIE }
            LibraryFilter.TV_SHOWS -> allMedia
                .filter { it.item.mediaType == MediaType.EPISODE }
                .distinctBy { it.item.showTmdbId ?: (it.item.showTitle ?: it.item.title) }
            LibraryFilter.FAVORITES -> allMedia.filter { it.item.isFavorite }
            LibraryFilter.OFFLINE -> allMedia.filter { it.completedDownload != null }
        }

        val searched = if (query.isBlank()) base else {
            val q = query.trim()
            base.filter {
                it.item.title.contains(q, ignoreCase = true) ||
                    (it.item.genres?.contains(q, ignoreCase = true) == true) ||
                    it.versions.any { v -> v.fileName.contains(q, ignoreCase = true) }
            }
        }

        when (sort) {
            LibrarySort.RECENT -> searched.sortedByDescending { it.item.addedAt }
            LibrarySort.TITLE -> searched.sortedBy { it.item.title.lowercase() }
            LibrarySort.RATING -> searched.sortedByDescending { it.item.rating ?: 0.0 }
            LibrarySort.YEAR -> searched.sortedByDescending { it.item.year ?: 0 }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background)
    ) {
        Text(
            text = "Library",
            color = DriveBoxColors.TextPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 10.dp)
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search titles, genres, filenames...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = DriveBoxColors.Surface,
                unfocusedContainerColor = DriveBoxColors.Surface,
                focusedBorderColor = DriveBoxColors.Primary,
                unfocusedBorderColor = DriveBoxColors.CardBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryFilter.entries) { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label) }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LibrarySort.entries.forEach { s ->
                FilterChip(
                    selected = sort == s,
                    onClick = { sort = s },
                    label = { Text(s.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.item.id }) { media ->
                PosterMediaCard(
                    media = media,
                    onClick = { onMediaClick(media.item.id) }
                )
            }
        }
    }
}
