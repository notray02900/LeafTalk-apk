package com.leaftalk.app.core.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.leaftalk.app.R
import com.leaftalk.app.core.network.NetworkStatus
import com.leaftalk.app.core.ui.theme.CallAmber
import com.leaftalk.app.core.ui.theme.CallCrimson
import com.leaftalk.app.core.ui.theme.DeepForestElevated
import com.leaftalk.app.core.ui.theme.DeepForestGreen
import com.leaftalk.app.core.ui.theme.EmeraldDark
import com.leaftalk.app.core.ui.theme.EmeraldGreen
import com.leaftalk.app.core.ui.theme.JetBrainsMonoFamily
import com.leaftalk.app.core.ui.theme.SoftMint
import com.leaftalk.app.core.webrtc.ConnectionQuality

data class BotanicalAvatarPreset(
    val id: String,
    val label: String,
    val startColor: Color,
    val endColor: Color
)

object BotanicalAvatarPresets {
    val all = listOf(
        BotanicalAvatarPreset("preset:emerald", "Emerald", Color(0xFF059669), Color(0xFF0F2E1E)),
        BotanicalAvatarPreset("preset:mint", "Mint", Color(0xFF34D399), Color(0xFF065F46)),
        BotanicalAvatarPreset("preset:sage", "Sage", Color(0xFF4D7C0F), Color(0xFF14532D)),
        BotanicalAvatarPreset("preset:pine", "Pine", Color(0xFF0D9488), Color(0xFF134E4A)),
        BotanicalAvatarPreset("preset:canopy", "Canopy", Color(0xFF15803D), Color(0xFF052E16))
    )

    fun find(avatarUrl: String): BotanicalAvatarPreset? =
        all.firstOrNull { it.id == avatarUrl }
}

@Composable
fun LeafTalkLogoMark(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.ic_leaftalk_emblem),
        contentDescription = stringResource(id = R.string.app_name),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
    )
}

@Composable
fun LeafAvatar(
    displayName: String,
    avatarUrl: String,
    size: Dp = 48.dp,
    showOnlineDot: Boolean = false,
    isOnline: Boolean = false,
    modifier: Modifier = Modifier
) {
    val preset = BotanicalAvatarPresets.find(avatarUrl) ?: BotanicalAvatarPresets.all.first()
    val initials = remember(displayName) {
        displayName.trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "L" }
    }

    Box(modifier = modifier.size(size)) {
        if (avatarUrl.startsWith("http") || avatarUrl.startsWith("content:")) {
            AsyncImage(
                model = avatarUrl,
                contentDescription = "$displayName avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(preset.startColor, preset.endColor)))
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                )
            }
        }

        if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.28f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(if (isOnline) EmeraldGreen else Color(0xFF9CA3AF))
            )
        }
    }
}

@Composable
fun LeafIdBadgeCard(
    leafId: String,
    username: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = DeepForestGreen),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Eco,
                        contentDescription = null,
                        tint = SoftMint,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "YOUR LEAFTALK ID",
                        style = MaterialTheme.typography.labelMedium,
                        color = SoftMint
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = leafId,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "@$username • SIM-free internet calling",
                    style = MaterialTheme.typography.bodySmall,
                    color = SoftMint.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = {
                        copyLeafIdToClipboard(context, leafId)
                        copied = true
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(DeepForestElevated)
                        .testTag("copy_leaf_id_button")
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = "Copy LeafTalk ID",
                        tint = SoftMint
                    )
                }

                IconButton(
                    onClick = { shareLeafId(context, leafId, username) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(EmeraldDark)
                        .testTag("share_leaf_id_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share LeafTalk ID",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

fun copyLeafIdToClipboard(context: Context, leafId: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("LeafTalk ID", leafId))
}

fun shareLeafId(context: Context, leafId: String, username: String) {
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_TEXT,
            "Call me on LeafTalk (SIM-free voice & video) using my ID: $leafId (@$username)"
        )
    }
    context.startActivity(Intent.createChooser(shareIntent, "Share LeafTalk ID"))
}

@Composable
fun OfflineNetworkBanner(
    networkStatus: NetworkStatus,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = !networkStatus.isOnline, modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("offline_network_banner")
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.WifiOff,
                    contentDescription = "No internet connection",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(id = R.string.offline_banner_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
fun ConnectionQualityPill(
    quality: ConnectionQuality,
    networkLabel: String,
    rttMs: Int?,
    usingRelay: Boolean,
    modifier: Modifier = Modifier
) {
    val (label, dotColor) = when (quality) {
        ConnectionQuality.EXCELLENT -> "HD • Excellent" to EmeraldGreen
        ConnectionQuality.GOOD -> "Good" to EmeraldGreen
        ConnectionQuality.FAIR -> "Fair" to CallAmber
        ConnectionQuality.POOR -> "Weak" to CallCrimson
        ConnectionQuality.UNKNOWN -> "Establishing" to SoftMint
    }
    val detail = buildString {
        append(label)
        append(" • ")
        append(networkLabel)
        if (rttMs != null) {
            append(" (${rttMs}ms)")
        }
        if (usingRelay) {
            append(" • TURN")
        }
    }

    Surface(
        color = Color.Black.copy(alpha = 0.42f),
        shape = RoundedCornerShape(50),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.SignalCellularAlt,
                contentDescription = "Connection quality",
                tint = dotColor,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
    }
}
