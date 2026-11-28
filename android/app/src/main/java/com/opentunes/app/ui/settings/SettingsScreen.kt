package com.opentunes.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentunes.app.core.config.AppConfig
import com.opentunes.app.ui.theme.Glassmorphism
import com.opentunes.app.ui.theme.HairlineDivider
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OnAccent
import com.opentunes.app.ui.theme.TextPrimary
import com.opentunes.app.ui.theme.TextSecondary
import com.opentunes.app.ui.theme.TextTertiary
import com.opentunes.app.ui.theme.bouncyPress

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    bottomOverlayPadding: Dp = 96.dp
) {
    val options by AppConfig.options.collectAsState()
    val accent = LocalOpenTunesAccent.current
    val reducedMotion = LocalReducedMotion.current
    val fontScale = LocalDensity.current.fontScale

    val formats = listOf("MP3", "FLAC", "OPUS", "WAV", "M4A")
    val bitrates = listOf("320k", "256k", "192k", "128k")
    val concurrencyOptions = listOf(1, 2, 3, 4, 5)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 18.dp, bottom = bottomOverlayPadding + 16.dp)
    ) {
        item {
            Text(
                text = "Settings",
                color = TextPrimary,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(bottom = 22.dp)
                    .semantics { heading() }
            )
        }

        // Audio format
        item {
            SectionTitle("Audio format")

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = if (fontScale >= 1.5f) 3 else 5
            ) {
                formats.forEach { fmt ->
                    val isSelected = options.format.equals(fmt, ignoreCase = true)
                    SettingsPillButton(
                        text = fmt,
                        isSelected = isSelected,
                        accent = accent,
                        onClick = { AppConfig.update { it.format = fmt.lowercase() } },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }

        // Bitrate (MP3 only)
        item {
            AnimatedVisibility(
                visible = options.format.equals("mp3", ignoreCase = true),
                enter = if (reducedMotion) fadeIn(snap()) else expandVertically() + fadeIn(),
                exit = if (reducedMotion) fadeOut(snap()) else shrinkVertically() + fadeOut()
            ) {
                Column {
                    SectionTitle("Bitrate")

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = if (fontScale >= 1.5f) 2 else 4
                    ) {
                        bitrates.forEach { br ->
                            val isSelected = options.bitrate.equals(br, ignoreCase = true)
                            SettingsPillButton(
                                text = br,
                                isSelected = isSelected,
                                accent = accent,
                                onClick = { AppConfig.update { it.bitrate = br } },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minWidth = 68.dp, minHeight = 48.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))
                }
            }
        }

        // Concurrent downloads
        item {
            SectionTitle("Concurrent downloads (1 to 5)")

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = if (fontScale >= 1.5f) 3 else 5
            ) {
                concurrencyOptions.forEach { num ->
                    val isSelected = options.concurrentDownloads == num
                    SettingsPillButton(
                        text = num.toString(),
                        isSelected = isSelected,
                        accent = accent,
                        onClick = { AppConfig.update { it.concurrentDownloads = num } },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
        }

        // Output directory
        item {
            SectionTitle("Output directory")

            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = options.outputDir,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Download options
        item {
            SectionTitle("Download options")

            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SettingSwitchRow(
                        title = "Embed artwork",
                        subtitle = "Write cover art into audio metadata tags",
                        checked = options.embedCover,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.embedCover = chk } }
                    )
                    SettingsDivider()
                    SettingSwitchRow(
                        title = "Fetch lyrics",
                        subtitle = "Download plain and synced lyrics via LRCLIB",
                        checked = options.fetchLyrics,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.fetchLyrics = chk } }
                    )
                    SettingsDivider()
                    SettingSwitchRow(
                        title = "Save synced .LRC",
                        subtitle = "Store sidecar synced lyrics beside audio files",
                        checked = options.saveLrc,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.saveLrc = chk } }
                    )
                    SettingsDivider()
                    SettingSwitchRow(
                        title = "Overwrite existing",
                        subtitle = "Redownload matching tracks already on disk",
                        checked = options.overwrite,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.overwrite = chk } }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Appearance
        item {
            SectionTitle("Appearance")

            LiquidGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SettingSwitchRow(
                        title = "Material You dynamic colors",
                        subtitle = "Tint controls using system wallpaper colors (Android 12+)",
                        checked = options.dynamicColors,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.dynamicColors = chk } }
                    )
                    SettingsDivider()
                    SettingSwitchRow(
                        title = "AMOLED pure black",
                        subtitle = "Deep black canvas beneath ambient gradients for OLED screens",
                        checked = options.amoledBlack,
                        accent = accent,
                        onCheckedChange = { chk -> AppConfig.update { it.amoledBlack = chk } }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = TextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .padding(bottom = 10.dp)
            .semantics { heading() }
    )
}

@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.6.dp)
            .background(HairlineDivider)
    )
}

@Composable
fun SettingsPillButton(
    text: String,
    isSelected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (isSelected) accent else Color(0x14FFFFFF))
            .border(
                width = 0.9.dp,
                brush = if (isSelected) {
                    Glassmorphism.glowBorder(accent, 0.85f)
                } else {
                    Glassmorphism.specularBorder(0.26f, 0.08f)
                },
                shape = shape
            )
            .bouncyPress(interactionSource, pressedScale = 0.94f)
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (isSelected) OnAccent else TextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccent,
                checkedTrackColor = accent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color(0xFF2B3242),
                uncheckedBorderColor = TextTertiary
            )
        )
    }
}
