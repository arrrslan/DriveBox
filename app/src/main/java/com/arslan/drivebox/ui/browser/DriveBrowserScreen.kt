package com.arslan.drivebox.ui.browser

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arslan.drivebox.AppContainer
import com.arslan.drivebox.data.drive.DriveFileDto
import com.arslan.drivebox.data.drive.SharedDriveDto
import com.arslan.drivebox.data.local.DriveFolderEntity
import com.arslan.drivebox.data.tmdb.MediaFilenameParser
import com.arslan.drivebox.ui.components.formatFileSize
import com.arslan.drivebox.ui.theme.DriveBoxColors
import kotlinx.coroutines.launch

private data class FolderCrumb(
    val folderId: String,
    val name: String,
    val driveId: String?,
    val driveName: String
)

@Composable
fun DriveBrowserScreen(
    container: AppContainer,
    onPlayMediaItem: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val libraryFolders by container.mediaRepository.observeLibraryFolders().collectAsState(initial = emptyList())
    val selectedFolderIds = remember(libraryFolders) { libraryFolders.map { it.folderId }.toSet() }

    var showSharedDrivesRoot by remember { mutableStateOf(false) }
    val breadcrumb = remember {
        mutableStateListOf(FolderCrumb("root", "My Drive", null, "My Drive"))
    }
    var sharedDrives by remember { mutableStateOf<List<SharedDriveDto>>(emptyList()) }
    var files by remember { mutableStateOf<List<DriveFileDto>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val currentCrumb = breadcrumb.lastOrNull()

    LaunchedEffect(showSharedDrivesRoot, currentCrumb) {
        isLoading = true
        errorMessage = null
        if (showSharedDrivesRoot && breadcrumb.isEmpty()) {
            container.mediaRepository.listSharedDrives()
                .onSuccess { sharedDrives = it }
                .onFailure { errorMessage = it.localizedMessage ?: "Failed to load Shared Drives" }
        } else if (currentCrumb != null) {
            container.mediaRepository.listFolderChildren(currentCrumb.folderId, currentCrumb.driveId)
                .onSuccess { files = it }
                .onFailure { errorMessage = it.localizedMessage ?: "Failed to load folder" }
        }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DriveBoxColors.Background)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (breadcrumb.size > 1 || (showSharedDrivesRoot && breadcrumb.isNotEmpty())) {
                IconButton(onClick = { breadcrumb.removeAt(breadcrumb.lastIndex) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = DriveBoxColors.TextPrimary
                    )
                }
            }
            Text(
                text = currentCrumb?.name ?: "Shared Drives",
                color = DriveBoxColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // My Drive vs Shared Drives tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilterChip(
                selected = !showSharedDrivesRoot,
                onClick = {
                    showSharedDrivesRoot = false
                    breadcrumb.clear()
                    breadcrumb.add(FolderCrumb("root", "My Drive", null, "My Drive"))
                },
                leadingIcon = { Icon(Icons.Rounded.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("My Drive") }
            )
            FilterChip(
                selected = showSharedDrivesRoot,
                onClick = {
                    showSharedDrivesRoot = true
                    breadcrumb.clear()
                },
                leadingIcon = { Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Shared Drives") }
            )
        }

        Spacer(Modifier.height(6.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DriveBoxColors.Primary)
            }
            return
        }

        errorMessage?.let { err ->
            Box(modifier = Modifier.padding(16.dp)) {
                Text(text = err, color = DriveBoxColors.Danger, style = MaterialTheme.typography.bodyMedium)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (showSharedDrivesRoot && breadcrumb.isEmpty()) {
                items(sharedDrives, key = { it.id }) { sd ->
                    val isAdded = sd.id in selectedFolderIds
                    DriveRowItem(
                        icon = Icons.Rounded.Groups,
                        title = sd.name,
                        subtitle = "Shared Drive",
                        isFolder = true,
                        isBookmarked = isAdded,
                        onClick = {
                            breadcrumb.add(FolderCrumb(sd.id, sd.name, sd.id, sd.name))
                        },
                        onBookmarkToggle = {
                            scope.launch {
                                container.mediaRepository.toggleLibraryFolder(
                                    DriveFolderEntity(
                                        folderId = sd.id,
                                        name = sd.name,
                                        driveId = sd.id,
                                        driveName = sd.name
                                    )
                                )
                            }
                        }
                    )
                }
            } else {
                items(files, key = { it.id }) { file ->
                    val isVideo = !file.isFolder && MediaFilenameParser.isVideoFile(file.name, file.mimeType)
                    val isAdded = file.id in selectedFolderIds
                    DriveRowItem(
                        icon = if (file.isFolder) Icons.Rounded.Folder else Icons.Rounded.PlayCircle,
                        title = file.name,
                        subtitle = if (file.isFolder) "Folder" else buildString {
                            append(formatFileSize(file.sizeBytes))
                            file.videoMediaMetadata?.height?.let { append(" • ${it}p") }
                        },
                        isFolder = file.isFolder,
                        isBookmarked = isAdded,
                        onClick = {
                            if (file.isFolder) {
                                breadcrumb.add(
                                    FolderCrumb(
                                        folderId = file.id,
                                        name = file.name,
                                        driveId = file.driveId ?: currentCrumb?.driveId,
                                        driveName = currentCrumb?.driveName ?: "My Drive"
                                    )
                                )
                            } else if (isVideo) {
                                scope.launch {
                                    val mediaId = container.mediaRepository.indexAndPrepareFileForPlayback(
                                        file = file,
                                        parentName = currentCrumb?.name
                                    )
                                    if (mediaId != null) {
                                        onPlayMediaItem(mediaId)
                                    }
                                }
                            }
                        },
                        onBookmarkToggle = if (file.isFolder) {
                            {
                                scope.launch {
                                    container.mediaRepository.toggleLibraryFolder(
                                        DriveFolderEntity(
                                            folderId = file.id,
                                            name = file.name,
                                            driveId = file.driveId ?: currentCrumb?.driveId,
                                            driveName = currentCrumb?.driveName ?: "My Drive"
                                        )
                                    )
                                }
                            }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveRowItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isFolder: Boolean,
    isBookmarked: Boolean,
    onClick: () -> Unit,
    onBookmarkToggle: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DriveBoxColors.Surface)
            .border(1.dp, DriveBoxColors.CardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isFolder) DriveBoxColors.AccentGold else DriveBoxColors.Primary,
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = DriveBoxColors.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = DriveBoxColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall
            )
        }
        if (onBookmarkToggle != null) {
            IconButton(onClick = onBookmarkToggle) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    contentDescription = "Toggle Library Folder",
                    tint = if (isBookmarked) DriveBoxColors.Success else DriveBoxColors.TextSecondary
                )
            }
        }
    }
}
