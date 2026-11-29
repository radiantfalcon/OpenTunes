package com.opentunes.app.ui.download

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.PlaylistOrderStore
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.library.RecommendationManager
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.LivingEqualizer
import com.opentunes.app.ui.theme.DarkPanelSurface
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.launch
import java.io.File

private sealed interface SpeedDialTileItem {
    data class Playlist(
        val name: String,
        val tracks: List<TrackMetadata>,
        val coverUrls: List<String>
    ) : SpeedDialTileItem

    data class Track(val track: TrackMetadata) : SpeedDialTileItem

    data object RandomDice : SpeedDialTileItem
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpeedDialSection(
    onTrackPlay: (TrackMetadata, List<TrackMetadata>) -> Unit,
    onTrackLongPress: (TrackMetadata) -> Unit,
    onEmptyActionClick: () -> Unit,
    onOpenPlaylist: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val options by AppConfig.options.collectAsState()
    val recentPlaylists by RecentlyPlayedManager.recentPlaylists.collectAsState()
    val recentTracks by RecentlyPlayedManager.recentTracks.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()
    val orderRevision by PlaylistOrderStore.revision.collectAsState()
    val currentPlaying by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale
    val scope = rememberCoroutineScope()

    val resolveCover = remember(context) {
        { track: TrackMetadata ->
            if (!track.coverUrl.isNullOrBlank()) {
                track
            } else if (track.sourceUrl != null) {
                val f = File(track.sourceUrl)
                val coverFile = File(File(context.cacheDir, "covers"), "${f.nameWithoutExtension}_cover.jpg")
                if (coverFile.exists() && coverFile.length() > 0L) {
                    track.copy(coverUrl = "file://${coverFile.absolutePath}")
                } else {
                    track
                }
            } else {
                track
            }
        }
    }

    val playlistGroups = remember(downloadedTracks, options.outputDir, orderRevision) {
        val baseDir = File(options.outputDir).canonicalFile
        val groups = linkedMapOf<String, MutableList<TrackMetadata>>()
        for (t in downloadedTracks) {
            val f = t.sourceUrl?.let { File(it).canonicalFile }
            val parent = f?.parentFile
            if (parent != null && !parent.absolutePath.equals(baseDir.absolutePath, ignoreCase = true)) {
                groups.getOrPut(parent.name) { mutableListOf() }.add(resolveCover(t))
            }
        }
        groups.mapValues { (name, rawList) ->
            PlaylistOrderStore.applyOrder(name, rawList)
        }.filterValues { it.isNotEmpty() }
    }

    val playedPlaylistTiles = remember(recentPlaylists, playlistGroups) {
        recentPlaylists.mapNotNull { entry ->
            val tracks = playlistGroups.entries
                .firstOrNull { it.key.equals(entry.name, ignoreCase = true) }
                ?.let { pair -> pair.key to pair.value }
                ?: return@mapNotNull null
            val covers = (listOfNotNull(entry.coverUrl) + tracks.second.mapNotNull { it.coverUrl })
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)
            SpeedDialTileItem.Playlist(
                name = tracks.first,
                tracks = tracks.second,
                coverUrls = covers
            )
        }
    }

    val speedDialTracks = remember(recentTracks, downloadedTracks) {
        val recommended = RecommendationManager.getRecommendedTracks(downloadedTracks, limit = 26)
        val combined = LinkedHashMap<String, TrackMetadata>()
        (recentTracks + recommended + downloadedTracks).forEach { raw ->
            val key = raw.sourceUrl ?: raw.sourceId ?: "${raw.title}_${raw.primaryArtist}"
            if (!combined.containsKey(key)) {
                combined[key] = resolveCover(raw)
            }
        }
        combined.values.take(26).toList()
    }

    val allTiles = remember(playedPlaylistTiles, speedDialTracks) {
        val baseTiles = mutableListOf<SpeedDialTileItem>().apply {
            addAll(playedPlaylistTiles)
            speedDialTracks.forEach { add(SpeedDialTileItem.Track(it)) }
        }
        if (baseTiles.isEmpty()) {
            emptyList()
        } else {
            // Place Random Dice in the bottom-right slot (9th position) of Page 1,
            // or at the trailing slot when fewer than 8 tiles exist.
            val pageOneHead = baseTiles.take(8)
            val tail = baseTiles.drop(8)
            pageOneHead + SpeedDialTileItem.RandomDice + tail
        }
    }

    val pages = remember(allTiles) {
        allTiles.chunked(9)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 14.dp)
    ) {
        if (pages.isEmpty()) {
            DarkPanelSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                tint = accent
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Your Speed Dial is empty",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Download tracks or paste a Spotify or YouTube link above to populate instant one-tap tiles.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    val ctaInteraction = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .bouncyPress(ctaInteraction)
                            .clickable(
                                interactionSource = ctaInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = onEmptyActionClick
                            )
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = OnAccent,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Find music",
                                color = OnAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            return
        }

        val pagerState = rememberPagerState(pageCount = { pages.size })

        HorizontalPager(
            state = pagerState,
            flingBehavior = PagerDefaults.flingBehavior(state = pagerState),
            pageSpacing = 14.dp,
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    if (pages.size > 1) {
                        customActions = listOfNotNull(
                            if (pagerState.currentPage > 0) {
                                CustomAccessibilityAction("Previous page") {
                                    scope.launch {
                                        if (reducedMotion) pagerState.scrollToPage(pagerState.currentPage - 1)
                                        else pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                    }
                                    true
                                }
                            } else null,
                            if (pagerState.currentPage < pages.lastIndex) {
                                CustomAccessibilityAction("Next page") {
                                    scope.launch {
                                        if (reducedMotion) pagerState.scrollToPage(pagerState.currentPage + 1)
                                        else pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                    }
                                    true
                                }
                            } else null
                        )
                    }
                }
        ) { pageIndex ->
            val pageTiles = pages[pageIndex]
            val rows = pageTiles.chunked(3)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowTiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            when (tile) {
                                is SpeedDialTileItem.Playlist -> {
                                    val isPlaylistCurrent = currentPlaying?.let { cur ->
                                        tile.tracks.any { t -> t.sourceUrl != null && t.sourceUrl == cur.sourceUrl }
                                    } ?: false

                                    SpeedDialPlaylistTile(
                                        playlist = tile,
                                        isCurrentPlaying = isPlaylistCurrent,
                                        isPlaying = isPlaying && isPlaylistCurrent,
                                        accent = accent,
                                        fontScale = fontScale,
                                        onPlayPlaylist = {
                                            if (tile.tracks.isNotEmpty()) {
                                                MusicPlayerManager.playTrack(
                                                    context = context,
                                                    track = tile.tracks.first(),
                                                    fullPlaylist = tile.tracks,
                                                    playlistKey = tile.name
                                                )
                                            }
                                        },
                                        onOpenPlaylist = { onOpenPlaylist(tile.name) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                is SpeedDialTileItem.Track -> {
                                    val track = tile.track
                                    val isCurrent = currentPlaying?.let {
                                        (it.sourceUrl != null && it.sourceUrl == track.sourceUrl) ||
                                            (it.sourceId != null && it.sourceId == track.sourceId)
                                    } ?: false

                                    SpeedDialTrackTile(
                                        track = track,
                                        isCurrentPlaying = isCurrent,
                                        isPlaying = isPlaying && isCurrent,
                                        accent = accent,
                                        fontScale = fontScale,
                                        onClick = { onTrackPlay(track, speedDialTracks) },
                                        onLongClick = { onTrackLongPress(track) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                SpeedDialTileItem.RandomDice -> {
                                    SpeedDialDiceTile(
                                        accent = accent,
                                        fontScale = fontScale,
                                        onClick = {
                                            val mixPool = (downloadedTracks.map(resolveCover) + speedDialTracks)
                                                .distinctBy { it.sourceUrl ?: it.sourceId ?: it.title }
                                            if (mixPool.isNotEmpty()) {
                                                val shuffled = mixPool.shuffled()
                                                onTrackPlay(shuffled.first(), shuffled)
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        repeat(3 - rowTiles.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        if (pages.size > 1) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = pagerState.currentPage > 0,
                            role = Role.Button,
                            onClickLabel = "Previous Speed Dial page"
                        ) {
                            scope.launch {
                                val target = (pagerState.currentPage - 1).coerceAtLeast(0)
                                if (reducedMotion) pagerState.scrollToPage(target)
                                else pagerState.animateScrollToPage(target)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous page",
                        tint = if (pagerState.currentPage > 0) TextPrimary else TextSecondary.copy(alpha = 0.36f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                repeat(pages.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    val width by animateDpAsState(
                        targetValue = if (selected) 20.dp else 6.dp,
                        animationSpec = if (reducedMotion) snap() else OpenTunesMotion.PillMorphDpSpring,
                        label = "SpeedDialDotWidth"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(width)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(if (selected) accent else Color.White.copy(alpha = 0.42f))
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = pagerState.currentPage < pages.lastIndex,
                            role = Role.Button,
                            onClickLabel = "Next Speed Dial page"
                        ) {
                            scope.launch {
                                val target = (pagerState.currentPage + 1).coerceAtMost(pages.lastIndex)
                                if (reducedMotion) pagerState.scrollToPage(target)
                                else pagerState.animateScrollToPage(target)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next page",
                        tint = if (pagerState.currentPage < pages.lastIndex) TextPrimary else TextSecondary.copy(alpha = 0.36f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedDialPlaylistTile(
    playlist: SpeedDialTileItem.Playlist,
    isCurrentPlaying: Boolean,
    isPlaying: Boolean,
    accent: Color,
    fontScale: Float,
    onPlayPlaylist: () -> Unit,
    onOpenPlaylist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tileInteraction = remember { MutableInteractionSource() }
    val arrowInteraction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Color(0xFF171C28))
            .border(
                width = if (isCurrentPlaying) 1.3.dp else 0.85.dp,
                brush = if (isCurrentPlaying) {
                    Glassmorphism.glowBorder(accent, 0.85f)
                } else {
                    Glassmorphism.specularBorder(0.36f, 0.12f)
                },
                shape = shape
            )
            .bouncyPress(tileInteraction, pressedScale = 0.94f)
            .clickable(
                interactionSource = tileInteraction,
                indication = null,
                role = Role.Button,
                onClickLabel = "Play ${playlist.name} playlist",
                onClick = onPlayPlaylist
            )
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Open ${playlist.name} playlist") {
                        onOpenPlaylist()
                        true
                    }
                )
            }
    ) {
        when {
            playlist.coverUrls.size >= 4 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(
                            model = playlist.coverUrls[0],
                            contentDescription = playlist.name,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                        AsyncImage(
                            model = playlist.coverUrls[1],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(
                            model = playlist.coverUrls[2],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                        AsyncImage(
                            model = playlist.coverUrls[3],
                            contentDescription = null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
            playlist.coverUrls.isNotEmpty() -> {
                AsyncImage(
                    model = playlist.coverUrls.first(),
                    contentDescription = playlist.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF1F2B40), Color(0xFF101622)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // Bottom atmospheric scrim
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xBD06080D),
                            Color(0xF005070B)
                        )
                    )
                )
        )

        // Top-left playlist indicator pill
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(7.dp)
                .clip(CircleShape)
                .background(Color(0xCC0A0F18))
                .border(0.7.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                contentDescription = "Playlist",
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
        }

        if (isCurrentPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xDD0A111D))
                    .border(0.7.dp, accent.copy(alpha = 0.75f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                LivingEqualizer(
                    isPlaying = isPlaying,
                    color = accent,
                    barWidth = 2.dp,
                    maxHeight = 11.dp
                )
            }
        }

        // Bottom title + direct open-playlist arrow button (48dp touch area)
        Text(
            text = playlist.name,
            color = if (isCurrentPlaying) accent else TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = if (fontScale >= 1.5f) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 9.dp, end = 36.dp, bottom = 8.dp)
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(48.dp)
                .bouncyPress(arrowInteraction, pressedScale = 0.86f)
                .clickable(
                    interactionSource = arrowInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "Open ${playlist.name} playlist",
                    onClick = onOpenPlaylist
                )
                .padding(6.dp),
            contentAlignment = Alignment.BottomEnd
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(0xDB0B101A))
                    .border(0.75.dp, Color.White.copy(alpha = 0.36f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Open playlist",
                    tint = TextPrimary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialTrackTile(
    track: TrackMetadata,
    isCurrentPlaying: Boolean,
    isPlaying: Boolean,
    accent: Color,
    fontScale: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Color(0xFF171C28))
            .border(
                width = if (isCurrentPlaying) 1.3.dp else 0.85.dp,
                brush = if (isCurrentPlaying) {
                    Glassmorphism.glowBorder(accent, 0.85f)
                } else {
                    Glassmorphism.specularBorder(0.32f, 0.08f)
                },
                shape = shape
            )
            .bouncyPress(interactionSource, pressedScale = 0.94f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "Play ${track.title}",
                onLongClickLabel = "Options for ${track.title}",
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        if (!track.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = track.coverUrl,
                contentDescription = "${track.title} by ${track.primaryArtist}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1D273B), Color(0xFF0E1420))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        // Bottom atmospheric scrim guaranteeing >= 7:1 text contrast over bright covers
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.60f)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xBD06080D),
                            Color(0xF005070B)
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(7.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(
                    if (isCurrentPlaying) Color(0xDD0A111D) else Color(0xB8080B12)
                )
                .border(
                    width = 0.7.dp,
                    color = if (isCurrentPlaying) accent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.34f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isCurrentPlaying) {
                LivingEqualizer(
                    isPlaying = isPlaying,
                    color = accent,
                    barWidth = 2.2.dp,
                    maxHeight = 12.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        Text(
            text = track.title,
            color = if (isCurrentPlaying) accent else TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = if (fontScale >= 1.5f) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 9.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SpeedDialDiceTile(
    accent: Color,
    fontScale: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.26f),
                        Color(0xFF151C2B),
                        Color(0xFF0E131E)
                    )
                )
            )
            .border(
                width = 0.95.dp,
                brush = Glassmorphism.glowBorder(accent, 0.58f),
                shape = shape
            )
            .bouncyPress(interactionSource, pressedScale = 0.93f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "Play random mix",
                onClick = onClick
            )
            .semantics {
                contentDescription = "Random shuffle mix"
            }
    ) {
        Icon(
            imageVector = Icons.Rounded.Casino,
            contentDescription = null,
            tint = accent,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 10.dp)
                .size(32.dp)
        )

        Text(
            text = "Random",
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = if (fontScale >= 1.5f) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 9.dp, vertical = 8.dp)
        )
    }
}
