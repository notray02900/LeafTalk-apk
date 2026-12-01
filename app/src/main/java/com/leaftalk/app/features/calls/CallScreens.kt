package com.leaftalk.app.features.calls

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.leaftalk.app.core.network.NetworkStatus
import com.leaftalk.app.core.ui.components.ConnectionQualityPill
import com.leaftalk.app.core.ui.components.LeafAvatar
import com.leaftalk.app.core.ui.theme.CallCrimson
import com.leaftalk.app.core.ui.theme.DeepForestElevated
import com.leaftalk.app.core.ui.theme.DeepForestGreen
import com.leaftalk.app.core.ui.theme.EmeraldGreen
import com.leaftalk.app.core.ui.theme.JetBrainsMonoFamily
import com.leaftalk.app.core.ui.theme.SoftMint
import com.leaftalk.app.core.webrtc.ActiveCallUiState
import com.leaftalk.app.data.models.CallStatus
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.features.callhistory.formatDurationSeconds
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSink
import kotlin.math.roundToInt

@Composable
fun IncomingCallScreen(
    callState: ActiveCallUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "incoming_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(DeepForestGreen, Color(0xFF07170F)))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("incoming_call_screen")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = DeepForestElevated,
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (callState.callType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                            contentDescription = null,
                            tint = SoftMint,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (callState.callType == CallType.VIDEO) "Incoming LeafTalk Video Call" else "Incoming LeafTalk Voice Call",
                            style = MaterialTheme.typography.labelLarge,
                            color = SoftMint
                        )
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(144.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(EmeraldGreen.copy(alpha = 0.22f))
                    )
                    LeafAvatar(
                        displayName = callState.peerName,
                        avatarUrl = callState.peerAvatarUrl,
                        size = 112.dp
                    )
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    text = callState.peerName,
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = callState.peerLeafId,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = SoftMint
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onDecline,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = CallCrimson,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("decline_call_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CallEnd,
                            contentDescription = "Decline call",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Decline", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onAccept,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = EmeraldGreen,
                            contentColor = DeepForestGreen
                        ),
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("accept_call_button")
                    ) {
                        Icon(
                            imageVector = if (callState.callType == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                            contentDescription = "Accept call",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Accept", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun VoiceCallScreen(
    callState: ActiveCallUiState,
    networkStatus: NetworkStatus,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = callState.status == CallStatus.CONNECTED
    val pulseTransition = rememberInfiniteTransition(label = "voice_pulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
        label = "voice_pulse_val"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(DeepForestGreen, Color(0xFF06150E)))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("voice_call_screen")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConnectionQualityPill(
                    quality = callState.stats.quality,
                    networkLabel = networkStatus.label,
                    rttMs = callState.stats.rttMs,
                    usingRelay = callState.stats.usingTurnRelay
                )
                if (callState.iceInfoSummary.isNotBlank()) {
                    Text(
                        text = callState.iceInfoSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = SoftMint.copy(alpha = 0.72f)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(146.dp)
                            .scale(if (isConnected) pulse else 1f)
                            .clip(CircleShape)
                            .background(EmeraldGreen.copy(alpha = if (isConnected) 0.24f else 0.12f))
                    )
                    LeafAvatar(
                        displayName = callState.peerName,
                        avatarUrl = callState.peerAvatarUrl,
                        size = 114.dp
                    )
                }

                Spacer(Modifier.height(22.dp))
                Text(
                    text = callState.peerName,
                    style = MaterialTheme.typography.headlineLarge,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = callState.peerLeafId,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                    color = SoftMint
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = statusLabel(callState),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = if (isConnected) JetBrainsMonoFamily else MaterialTheme.typography.titleLarge.fontFamily
                    ),
                    color = if (callState.status == CallStatus.RECONNECTING) Color(0xFFFBBF24) else Color.White
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CallControlToggle(
                        icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                        label = if (callState.isMuted) "Unmute" else "Mute",
                        active = callState.isMuted,
                        onClick = onToggleMute,
                        tag = "voice_mute_button"
                    )

                    CallControlToggle(
                        icon = if (callState.isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeDown,
                        label = if (callState.isSpeakerOn) "Speaker On" else "Speaker",
                        active = callState.isSpeakerOn,
                        onClick = onToggleSpeaker,
                        tag = "voice_speaker_button"
                    )
                }

                IconButton(
                    onClick = onEndCall,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = CallCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .size(72.dp)
                        .testTag("voice_end_call_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.CallEnd,
                        contentDescription = "End call",
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun VideoCallScreen(
    callState: ActiveCallUiState,
    networkStatus: NetworkStatus,
    eglBaseContext: EglBase.Context,
    onAttachVideoSinks: (local: VideoSink?, remote: VideoSink?) -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    var localRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    var remoteRenderer by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    DisposableEffect(localRenderer, remoteRenderer) {
        onAttachVideoSinks(localRenderer, remoteRenderer)
        onDispose {
            onAttachVideoSinks(null, null)
            try {
                localRenderer?.release()
            } catch (_: Exception) { }
            try {
                remoteRenderer?.release()
            } catch (_: Exception) { }
        }
    }

    var pipOffsetX by remember { mutableFloatStateOf(0f) }
    var pipOffsetY by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_call_screen")
    ) {
        val density = LocalDensity.current
        val maxDragX = with(density) { (maxWidth - 136.dp).toPx().coerceAtLeast(0f) }
        val maxDragY = with(density) { (maxHeight - 280.dp).toPx().coerceAtLeast(0f) }

        // Fullscreen Remote Video
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).apply {
                    init(eglBaseContext, null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    setEnableHardwareScaler(true)
                    setMirror(false)
                    remoteRenderer = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Fallback overlay before remote stream connects
        if (callState.status != CallStatus.CONNECTED) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DeepForestGreen.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LeafAvatar(
                        displayName = callState.peerName,
                        avatarUrl = callState.peerAvatarUrl,
                        size = 96.dp
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = callState.peerName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = statusLabel(callState),
                        style = MaterialTheme.typography.titleMedium,
                        color = SoftMint
                    )
                }
            }
        }

        // Top HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = callState.peerName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                    Text(
                        text = statusLabel(callState),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                        color = SoftMint
                    )
                }
            }
            ConnectionQualityPill(
                quality = callState.stats.quality,
                networkLabel = networkStatus.label,
                rttMs = callState.stats.rttMs,
                usingRelay = callState.stats.usingTurnRelay
            )
        }

        // Movable Local PiP Preview
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 92.dp, end = 16.dp)
                .offset { IntOffset(pipOffsetX.roundToInt(), pipOffsetY.roundToInt()) }
                .size(width = 112.dp, height = 160.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(2.dp, SoftMint.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                .background(DeepForestGreen)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        pipOffsetX = (pipOffsetX + dragAmount.x).coerceIn(-maxDragX, 0f)
                        pipOffsetY = (pipOffsetY + dragAmount.y).coerceIn(0f, maxDragY)
                    }
                }
                .testTag("local_video_pip")
        ) {
            if (callState.isCameraEnabled) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply {
                            init(eglBaseContext, null)
                            setZOrderMediaOverlay(true)
                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            setEnableHardwareScaler(true)
                            setMirror(true)
                            localRenderer = this
                        }
                    },
                    update = { renderer ->
                        renderer.setMirror(callState.isFrontCamera)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.VideocamOff,
                        contentDescription = "Camera off",
                        tint = SoftMint
                    )
                }
            }
        }

        // Bottom Controls Dock
        Surface(
            color = Color.Black.copy(alpha = 0.56f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 20.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallControlToggle(
                    icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                    label = "Mic",
                    active = callState.isMuted,
                    onClick = onToggleMute,
                    tag = "video_mute_button"
                )
                CallControlToggle(
                    icon = if (callState.isCameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                    label = "Cam",
                    active = !callState.isCameraEnabled,
                    onClick = onToggleCamera,
                    tag = "video_camera_toggle_button"
                )
                CallControlToggle(
                    icon = Icons.Filled.Cameraswitch,
                    label = "Flip",
                    active = false,
                    onClick = onSwitchCamera,
                    tag = "video_switch_camera_button"
                )
                CallControlToggle(
                    icon = if (callState.isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeDown,
                    label = "Audio",
                    active = callState.isSpeakerOn,
                    onClick = onToggleSpeaker,
                    tag = "video_speaker_button"
                )
                IconButton(
                    onClick = onEndCall,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = CallCrimson,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("video_end_call_button")
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = "End video call")
                }
            }
        }
    }
}

@Composable
private fun CallControlToggle(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (active) Color.White else Color.White.copy(alpha = 0.18f),
                contentColor = if (active) DeepForestGreen else Color.White
            ),
            modifier = Modifier
                .size(52.dp)
                .testTag(tag)
        ) {
            Icon(imageVector = icon, contentDescription = label)
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}

private fun statusLabel(state: ActiveCallUiState): String = when (state.status) {
    CallStatus.RINGING -> if (state.isOutgoing) "Ringing..." else "Incoming..."
    CallStatus.CONNECTING -> "Connecting..."
    CallStatus.CONNECTED -> formatDurationSeconds(state.durationSeconds)
    CallStatus.RECONNECTING -> "Reconnecting..."
    CallStatus.ENDED -> "Call Ended"
    CallStatus.DECLINED -> "Declined"
    CallStatus.MISSED -> "No Answer"
    CallStatus.CANCELLED -> "Cancelled"
    CallStatus.FAILED -> "Connection Failed"
}
