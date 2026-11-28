package com.opentunes.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opentunes.app.ui.theme.AccentBlue
import com.opentunes.app.ui.theme.CrimsonAlert
import com.opentunes.app.ui.theme.LiquidGlassSurface
import com.opentunes.app.ui.theme.LocalOpenTunesAccent
import com.opentunes.app.ui.theme.LocalReducedMotion
import com.opentunes.app.ui.theme.OpenTunesMotion
import com.opentunes.app.ui.theme.SignalEmerald
import com.opentunes.app.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class FeedbackTone {
    INFO, SUCCESS, DESTRUCTIVE
}

@Immutable
data class FeedbackMessage(
    val id: Long,
    val text: String,
    val tone: FeedbackTone = FeedbackTone.INFO
)

object LiquidFeedbackManager {
    private val idGen = AtomicLong(0L)
    private val _message = MutableStateFlow<FeedbackMessage?>(null)
    val message = _message.asStateFlow()

    fun show(text: String, tone: FeedbackTone = FeedbackTone.INFO) {
        _message.value = FeedbackMessage(id = idGen.incrementAndGet(), text = text, tone = tone)
    }

    fun dismiss(id: Long) {
        if (_message.value?.id == id) {
            _message.value = null
        }
    }
}

@Composable
fun LiquidFeedbackPill(modifier: Modifier = Modifier) {
    val msg by LiquidFeedbackManager.message.collectAsState()
    val reducedMotion = LocalReducedMotion.current
    val accent = LocalOpenTunesAccent.current

    LaunchedEffect(msg?.id) {
        val current = msg ?: return@LaunchedEffect
        delay(2200L)
        LiquidFeedbackManager.dismiss(current.id)
    }

    AnimatedVisibility(
        visible = msg != null,
        modifier = modifier,
        enter = if (reducedMotion) {
            fadeIn()
        } else {
            slideInVertically(
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.78f,
                    stiffness = 400f
                ),
                initialOffsetY = { it / 2 }
            ) + scaleIn(
                animationSpec = OpenTunesMotion.SnappyTapSpring,
                initialScale = 0.92f
            ) + fadeIn()
        },
        exit = if (reducedMotion) {
            fadeOut()
        } else {
            slideOutVertically(targetOffsetY = { it / 2 }) + scaleOut(targetScale = 0.94f) + fadeOut()
        }
    ) {
        val activeMsg = msg ?: return@AnimatedVisibility
        val iconColor: Color = when (activeMsg.tone) {
            FeedbackTone.SUCCESS -> SignalEmerald
            FeedbackTone.DESTRUCTIVE -> CrimsonAlert
            FeedbackTone.INFO -> accent.takeIf { it != Color.Unspecified } ?: AccentBlue
        }
        val icon = when (activeMsg.tone) {
            FeedbackTone.SUCCESS -> Icons.Rounded.CheckCircle
            FeedbackTone.DESTRUCTIVE -> Icons.Rounded.DeleteOutline
            FeedbackTone.INFO -> Icons.Rounded.Info
        }

        LiquidGlassSurface(
            modifier = Modifier.semantics {
                liveRegion = if (activeMsg.tone == FeedbackTone.DESTRUCTIVE) {
                    LiveRegionMode.Assertive
                } else {
                    LiveRegionMode.Polite
                }
            },
            shape = CircleShape,
            tint = iconColor,
            elevated = true,
            shadowElevation = 14.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = activeMsg.text,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
