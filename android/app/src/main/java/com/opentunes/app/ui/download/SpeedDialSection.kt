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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.opentunes.app.core.library.LibraryRepository
import com.opentunes.app.core.library.RecentlyPlayedManager
import com.opentunes.app.core.library.RecommendationManager
import com.opentunes.app.core.models.TrackMetadata
import com.opentunes.app.service.MusicPlayerManager
import com.opentunes.app.ui.components.LivingEqualizer
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.bouncyPress
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpeedDialSection(
    onTrackPlay: (TrackMetadata, List<TrackMetadata>) -> Unit,
    onTrackLongPress: (TrackMetadata) -> Unit,
    onEmptyActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val recentTracks by RecentlyPlayedManager.recentTracks.collectAsState()
    val downloadedTracks by LibraryRepository.tracks.collectAsState()
    val currentPlaying by MusicPlayerManager.currentTrack.collectAsState()
    val isPlaying by MusicPlayerManager.isPlaying.collectAsState()
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale
    val scope = rememberCoroutineScope()

    val speedDialTracks = remember(recentTracks, downloadedTracks) {
        val recommended = RecommendationManager.getRecommendedTracks(downloadedTracks, limit = 27)
        val combined = LinkedHashMap<String, TrackMetadata>()

        val resolveCover = { track: TrackMetadata ->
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

        (recentTracks + recommended + downloadedTracks).forEach { raw ->
            val key = raw.sourceUrl ?: raw.sourceId ?: "${raw.title}_${raw.primaryArtist}"
            if (!combined.containsKey(key)) {
                combined[key] = resolveCover(raw)
            }
        }
        combined.values.take(27).toList()
    }

    val pages = remember(speedDialTracks) {
        speedDialTracks.chunked(9)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Speed dial",
                color = TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )

            if (speedDialTracks.isNotEmpty()) {
                val shuffleInteraction = remember { MutableInteractionSource() }
                LiquidGlassSurface(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .bouncyPress(shuffleInteraction)
                        .clickable(
                            interactionSource = shuffleInteraction,
                            indication = null,
                            role = Role.Button,
                            onClick = {
                                val pick = speedDialTracks.random()
                                onTrackPlay(pick, speedDialTracks.shuffled())
                            }
                        ),
                    shape = CircleShape,
                    tint = accent,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Quick mix",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (pages.isEmpty()) {
            LiquidGlassSurface(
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
                                tint = Color(0xFF071324),
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Find music",
                                color = Color(0xFF071324),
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
            val pageTracks = pages[pageIndex]
            val rows = pageTracks.chunked(3)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { rowTracks ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowTracks.forEach { track ->
                            val isCurrent = currentPlaying?.let {
                                (it.sourceUrl != null && it.sourceUrl == track.sourceUrl) ||
                                    (it.sourceId != null && it.sourceId == track.sourceId)
                            } ?: false

                            SpeedDialGlassTile(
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
                        repeat(3 - rowTracks.size) {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialGlassTile(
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

        // Subtle glass top-right status pill (living equalizer when active, quiet glass play badge at rest)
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

        // Bottom title glass label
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
