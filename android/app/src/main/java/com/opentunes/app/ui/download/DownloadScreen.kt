package com.opentunes.app.ui.download

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.opentunes.app.R
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.download.DownloadManager
import com.opentunes.app.core.download.DownloadTaskSnapshot
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistCatalogLogic
import com.opentunes.app.core.library.PlaylistOrderStore
import com.opentunes.app.core.library.PlayStatsLogic
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.library.UserPlaylistStore
import com.opentunes.app.core.models.PlaylistInfo
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.core.spotify.SpotifyExtractor
import com.opentunes.app.core.youtube.YouTubeMusicExtractor
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.FeedbackTone
import com.opentunes.app.ui.components.LiquidFeedbackManager
import com.opentunes.app.ui.components.PlaylistPickerMode
import com.opentunes.app.ui.components.PlaylistPickerSheet
import com.opentunes.app.ui.components.SearchTrackActionSheet
import com.opentunes.app.ui.components.TrackActionSheet
import com.opentunes.app.ui.components.UnifiedSongRow
import com.opentunes.app.ui.theme.DarkPanelSurface
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.SignalEmerald
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

object DownloadSearchState {
    var searchQuery by mutableStateOf("")
    var isSearching by mutableStateOf(false)
    var searchResults by mutableStateOf<List<TrackMetadata>>(emptyList())
    var resolvedPlaylist by mutableStateOf<PlaylistInfo?>(null)
    var isResolvingUrl by mutableStateOf(false)
}

@Composable
fun DownloadScreen(
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 96.dp,
    onOpenPlaylist: (String) -> Unit = {}
) {
    var searchQuery by remember { DownloadSearchState::searchQuery }
    var isSearching by remember { DownloadSearchState::isSearching }
    var searchResults by remember { DownloadSearchState::searchResults }
    var resolvedPlaylist by remember { DownloadSearchState::resolvedPlaylist }
    var isResolvingUrl by remember { DownloadSearchState::isResolvingUrl }
    var searchError by remember { mutableStateOf<String?>(null) }

    val options by AppConfig.options.collectAsState()
    val tasks by DownloadManager.tasks.collectAsState()
    val batchSummary = rememberDownloadBatchSummary(tasks)
    val playStats by RecentlyPlayedManager.playStats.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()
    val userPlaylists by UserPlaylistStore.playlists.collectAsState()
    val orderRevision by PlaylistOrderStore.revision.collectAsState()
    val availablePlaylists = remember(downloadedTracks, userPlaylists, options.outputDir, orderRevision) {
        PlaylistCatalogLogic.mergePlaylists(
            downloadedTracks = downloadedTracks,
            baseOutputDir = options.outputDir,
            userPlaylists = userPlaylists
        ) { name, list ->
            PlaylistOrderStore.applyOrder(name, list)
        }.values.toList()
    }
    val mostRepeated = remember(playStats, downloadedTracks) {
        PlayStatsLogic.selectMostRepeated(
            stats = playStats,
            libraryTracks = downloadedTracks,
            minRepeats = 2,
            limit = 15
        )
    }
    val currentPlayingTrack by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    var feedActionTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }
    var searchActionTargetTrack by remember { mutableStateOf<TrackMetadata?>(null) }
    var playlistPickerTarget by remember { mutableStateOf<Pair<TrackMetadata, PlaylistPickerMode>?>(null) }

    val isDirectLinkQuery = remember(searchQuery) {
        SearchQueryClassifier.isDirectMediaLink(searchQuery) ||
            SpotifyExtractor.isSpotifyUrl(searchQuery.trim()) ||
            YouTubeMusicExtractor.isYouTubeUrl(searchQuery.trim())
    }

    LaunchedEffect(searchQuery) {
        searchError = null
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            searchResults = emptyList()
            resolvedPlaylist = null
            isSearching = false
            isResolvingUrl = false
            return@LaunchedEffect
        }

        if (isDirectLinkQuery) {
            searchResults = emptyList()
            isSearching = false
            isResolvingUrl = true
            try {
                resolvedPlaylist = if (SpotifyExtractor.isSpotifyUrl(query)) {
                    SpotifyExtractor.getMetadata(query)
                } else {
                    YouTubeMusicExtractor.getMetadata(query)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resolvedPlaylist = null
                searchError = e.message ?: "Failed to resolve link"
                LiquidFeedbackManager.show("Could not resolve link", FeedbackTone.DESTRUCTIVE)
            } finally {
                isResolvingUrl = false
            }
        } else {
            resolvedPlaylist = null
            isResolvingUrl = false
            delay(350)
            isSearching = true
            try {
                searchResults = YouTubeMusicExtractor.searchLive(query)
                if (searchResults.isNotEmpty()) {
                    com.opentunes.app.core.youtube.InnerTubeStreamResolver.preResolveSearchTop(searchResults)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchResults = emptyList()
                searchError = e.message ?: "Search failed"
            } finally {
                isSearching = false
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = bottomOverlayPadding + 16.dp)
    ) {
        // Brand Logo Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp, top = 2.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_cli_logo),
                    contentDescription = "OpenTunes",
                    modifier = Modifier
                        .height(32.dp)
                        .fillMaxWidth(0.68f),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart
                )
            }
        }

        // Tonal Search Capsule (Liquid Glass reserved strictly for bottom chrome)
        item {
            var isFocused by remember { mutableStateOf(false) }
            val borderBrush = if (isFocused) {
                Glassmorphism.glowBorder(accent, 0.85f)
            } else {
                Glassmorphism.specularBorder(0.40f, 0.22f)
            }

            DarkPanelSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                tint = if (isFocused) accent else Color.Transparent,
                elevated = isFocused,
                borderBrush = borderBrush
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester)
                        .onFocusChanged { isFocused = it.isFocused }
                        .semantics {
                            contentDescription = "Paste Spotify or YouTube link, or search tracks"
                        },
                    placeholder = {
                        Text(
                            text = "Paste Spotify or YouTube link, or search...",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = if (isFocused) accent else TextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    },
                    trailingIcon = {
                        AnimatedVisibility(
                            visible = searchQuery.isNotEmpty(),
                            enter = if (reducedMotion) fadeIn(snap()) else fadeIn() + scaleIn(),
                            exit = if (reducedMotion) fadeOut(snap()) else fadeOut() + scaleOut()
                        ) {
                            IconButton(
                                onClick = {
                                    searchQuery = ""
                                    searchResults = emptyList()
                                    resolvedPlaylist = null
                                    searchError = null
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = "Clear search",
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = accent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
        }

        // Simplified 4-Metric Liquid Glass Downloading Window
        item {
            CompactDownloadWindow(
                summary = batchSummary,
                modifier = Modifier.padding(bottom = if (batchSummary.isVisible) 16.dp else 0.dp)
            )
        }

        val showHomeFeeds = searchQuery.isBlank() &&
            !isSearching &&
            !isResolvingUrl &&
            resolvedPlaylist == null

        if (showHomeFeeds) {
            item {
                SpeedDialSection(
                    onTrackPlay = { track, queueList ->
                        playTrackFromFeed(context, track, queueList)
                    },
                    onOpenPlaylist = onOpenPlaylist,
                    onTrackLongPress = { track ->
                        feedActionTargetTrack = track
                    },
                    onEmptyActionClick = {
                        searchFocusRequester.requestFocus()
                    }
                )
            }

            // Most repeated shelf filtered strictly to tracks with repeatCount >= 2
            if (mostRepeated.isNotEmpty()) {
                item {
                    MostRepeatedShelfSection(
                        tracks = mostRepeated,
                        onTrackClick = { track ->
                            playTrackFromFeed(context, track, mostRepeated)
                        }
                    )
                }
            }
        }

        // Link resolution loading / error / result
        if (isResolvingUrl) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accent, modifier = Modifier.size(32.dp))
                }
            }
        } else if (searchError != null && searchResults.isEmpty() && resolvedPlaylist == null) {
            item {
                DarkPanelSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(
                        text = searchError ?: "Something went wrong. Check your link and try again.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else if (resolvedPlaylist != null) {
            val pl = resolvedPlaylist!!
            val taskSnapshots = tasks.map {
                DownloadTaskSnapshot(
                    id = it.id,
                    title = it.track.title,
                    status = it.status.value,
                    progressPercent = it.progressPercent.value,
                    speedStr = it.speedStr.value,
                    playlistTitle = it.playlistTitle
                )
            }
            val isPlaylistActive = SearchQueryClassifier.isPlaylistDownloading(pl.title, taskSnapshots)

            item {
                DarkPanelSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    shape = RoundedCornerShape(22.dp),
                    tint = accent,
                    elevated = true
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = pl.coverUrl,
                            contentDescription = "${pl.title} cover",
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1E2432)),
                            contentScale = ContentScale.Crop
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pl.title,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${pl.author}, ${pl.totalTracks} songs",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = {
                                    if (!isPlaylistActive) {
                                        DownloadManager.enqueuePlaylist(pl)
                                        LiquidFeedbackManager.show(
                                            "Queued ${pl.totalTracks} songs",
                                            FeedbackTone.SUCCESS
                                        )
                                    }
                                },
                                enabled = !isPlaylistActive,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accent,
                                    contentColor = OnAccent,
                                    disabledContainerColor = accent.copy(alpha = 0.24f),
                                    disabledContentColor = TextPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaylistActive) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isPlaylistActive) "Downloading" else "Download all (${pl.totalTracks})",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Search Results in Unified Continuous Song List
        if (isSearching) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accent, modifier = Modifier.size(28.dp))
                }
            }
        } else if (
            SearchQueryClassifier.shouldShowNoSearchResults(
                query = searchQuery,
                isDirectLink = isDirectLinkQuery,
                isSearching = isSearching,
                isResolvingUrl = isResolvingUrl,
                hasResolvedPlaylist = resolvedPlaylist != null,
                hasError = searchError != null,
                searchResultsEmpty = searchResults.isEmpty()
            )
        ) {
            item {
                Text(
                    text = "No matching tracks found for \"$searchQuery\".",
                    color = TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 18.dp, horizontal = 4.dp)
                )
            }
        } else if (searchQuery.isNotBlank() && searchResults.isNotEmpty()) {
            item {
                Text(
                    text = "Search results (${searchResults.size})",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 10.dp, start = 4.dp)
                )
            }

            itemsIndexed(
                items = searchResults,
                key = { idx, item -> "${idx}_${item.sourceId ?: item.title}" }
            ) { idx, track ->
                val isCurrent = currentPlayingTrack?.let {
                    (it.sourceId != null && it.sourceId == track.sourceId) ||
                        (it.title == track.title && it.primaryArtist == track.primaryArtist)
                } ?: false

                UnifiedSongRow(
                    track = track,
                    index = idx,
                    totalCount = searchResults.size,
                    isCurrentPlaying = isCurrent,
                    isPlaying = isPlaying && isCurrent,
                    onClick = {
                        playTrackFromFeed(context, track, searchResults)
                    },
                    onMenuClick = {
                        searchActionTargetTrack = track
                    }
                )
            }
        }
    }

    searchActionTargetTrack?.let { target ->
        SearchTrackActionSheet(
            track = target,
            onDismiss = { searchActionTargetTrack = null },
            onDownload = {
                DownloadManager.enqueue(target, playlistTitle = "")
                LiquidFeedbackManager.show("Downloading \"${target.title}\" to All songs", FeedbackTone.SUCCESS)
                searchActionTargetTrack = null
            },
            onAddToPlaylist = {
                playlistPickerTarget = target to PlaylistPickerMode.ADD_ONLY
                searchActionTargetTrack = null
            },
            onAddToPlaylistAndDownload = {
                playlistPickerTarget = target to PlaylistPickerMode.ADD_AND_DOWNLOAD
                searchActionTargetTrack = null
            }
        )
    }

    playlistPickerTarget?.let { (target, mode) ->
        PlaylistPickerSheet(
            track = target,
            mode = mode,
            playlists = availablePlaylists,
            onCreatePlaylist = { title ->
                UserPlaylistStore.createPlaylist(title, availablePlaylists.map { it.name })?.name
            },
            onConfirm = { selectedPlaylists ->
                if (mode == PlaylistPickerMode.ADD_ONLY) {
                    UserPlaylistStore.addTrackToPlaylists(target, selectedPlaylists)
                    LiquidFeedbackManager.show(
                        "Added to ${selectedPlaylists.size} ${if (selectedPlaylists.size == 1) "playlist" else "playlists"}",
                        FeedbackTone.SUCCESS
                    )
                } else {
                    val folderNames = availablePlaylists.filter { it.hasFolderTracks }.map { it.name }.toSet()
                    val plan = PlaylistCatalogLogic.resolveAddAndDownloadPlan(selectedPlaylists, folderNames)
                    if (plan.customPlaylistTargets.isNotEmpty()) {
                        UserPlaylistStore.addTrackToPlaylists(target, plan.customPlaylistTargets)
                    }
                    DownloadManager.enqueue(target, playlistTitle = plan.downloadPlaylistFolder)
                    val destLabel = if (plan.customPlaylistTargets.isEmpty()) {
                        "All downloaded songs"
                    } else {
                        plan.customPlaylistTargets.joinToString(", ")
                    }
                    LiquidFeedbackManager.show("Downloading to $destLabel", FeedbackTone.SUCCESS)
                }
                playlistPickerTarget = null
            },
            onDismiss = { playlistPickerTarget = null }
        )
    }

    feedActionTargetTrack?.let { target ->
        TrackActionSheet(
            track = target,
            playlistName = null,
            allowDelete = !target.sourceUrl.isNullOrBlank() && File(target.sourceUrl).exists(),
            onDismiss = { feedActionTargetTrack = null }
        )
    }
}

@Composable
private fun MostRepeatedShelfSection(
    tracks: List<TrackMetadata>,
    onTrackClick: (TrackMetadata) -> Unit
) {
    val context = LocalContext.current
    val accent = LocalOpenTunesAccent.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 12.dp)
    ) {
        Text(
            text = "Most repeated",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(bottom = 10.dp)
                .semantics { heading() }
        )

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(tracks, key = { idx, t -> "${idx}_${t.sourceUrl ?: t.sourceId ?: t.title}" }) { _, track ->
                val interactionSource = remember { MutableInteractionSource() }
                val coverModel = remember(track.coverUrl, track.sourceUrl) {
                    if (!track.coverUrl.isNullOrBlank()) {
                        track.coverUrl
                    } else if (track.sourceUrl != null) {
                        val f = File(track.sourceUrl)
                        val coverFile = File(File(context.cacheDir, "covers"), "${f.nameWithoutExtension}_cover.jpg")
                        if (coverFile.exists() && coverFile.length() > 0L) "file://${coverFile.absolutePath}" else null
                    } else null
                }

                Column(
                    modifier = Modifier
                        .width(120.dp)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                            role = Role.Button,
                            onClickLabel = "Play ${track.title}",
                            onClick = { onTrackClick(track) }
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF191F2C))
                            .border(
                                width = 0.9.dp,
                                brush = Glassmorphism.specularBorder(0.32f, 0.08f),
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        if (!coverModel.isNullOrBlank()) {
                            val coverRequest = remember(coverModel, context) {
                                ImageRequest.Builder(context).data(coverModel).size(320).build()
                            }
                            AsyncImage(
                                model = coverRequest,
                                contentDescription = track.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(7.dp)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xB8080B12))
                                .border(0.7.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(7.dp))

                    Text(
                        text = track.title,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.primaryArtist,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun playTrackFromFeed(
    context: android.content.Context,
    track: TrackMetadata,
    playlistContext: List<TrackMetadata>
) {
    com.opentunes.app.core.youtube.StreamLatencyTracer.markT0Click(track.title)
    val queueList = if (playlistContext.isNotEmpty()) playlistContext else listOf(track)
    MusicPlayerManager.playTrack(
        context = context,
        track = track,
        fullPlaylist = queueList
    )
}
