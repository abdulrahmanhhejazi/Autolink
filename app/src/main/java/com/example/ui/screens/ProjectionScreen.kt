package com.example.ui.screens

import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as ComposeSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.AspectScaleMode
import com.example.model.AudioRoutingMode
import com.example.model.ConnectionState
import com.example.model.ReceiverConfig
import com.example.model.SessionTelemetry
import com.example.ui.MonjaroStrings
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusError
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Immersive Full-Screen Android Auto Projection Surface with:
 * - Zero-copy Hardware/Software H.264 MediaCodec SurfaceView
 * - Multi-touch coordinate mapping to AAP InputEvent packets
 * - Auto-dimming Draggable Floating Quick-Control Orb (no SYSTEM_ALERT_WINDOW needed!)
 */
@Composable
fun ProjectionScreen(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    connectionState: ConnectionState,
    onAttachSurface: (Surface?) -> Unit,
    onTouchEvent: (action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) -> Unit,
    onToggleAudioMode: () -> Unit,
    onToggleNightMode: () -> Unit,
    onToggleAspectMode: () -> Unit,
    onReturnToDashboard: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onReturnToDashboard()
    }

    val telemetry: SessionTelemetry? = (connectionState as? ConnectionState.Connected)?.telemetry
    val streamWidth = telemetry?.videoWidth ?: config.resolutionPreset.width
    val streamHeight = telemetry?.videoHeight ?: config.resolutionPreset.height
    val streamAspect = (streamWidth.toFloat() / streamHeight.coerceAtLeast(1).toFloat()).coerceIn(1.2f, 3.2f)

    var quickMenuExpanded by remember { mutableStateOf(false) }
    var lastOrbInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isOrbDimmed by remember { mutableStateOf(false) }
    var orbOffsetX by remember { mutableFloatStateOf(24f) }
    var orbOffsetY by remember { mutableFloatStateOf(24f) }

    LaunchedEffect(lastOrbInteractionMs, quickMenuExpanded) {
        if (quickMenuExpanded) {
            isOrbDimmed = false
        } else {
            isOrbDimmed = false
            delay(4000L)
            isOrbDimmed = true
        }
    }

    val orbAlpha by animateFloatAsState(
        targetValue = if (isOrbDimmed && !quickMenuExpanded) 0.34f else 0.96f,
        animationSpec = spring(),
        label = "orbAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val surfaceModifier = if (config.aspectMode == AspectScaleMode.FILL_WIDE) {
            Modifier.fillMaxSize()
        } else {
            Modifier
                .fillMaxSize()
                .aspectRatio(streamAspect, matchHeightConstraintsFirst = false)
        }

        AndroidView(
            modifier = surfaceModifier.testTag("aa_projection_surface"),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            onAttachSurface(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            onAttachSurface(holder.surface)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            onAttachSurface(null)
                        }
                    })

                    setOnTouchListener { view, event ->
                        val vw = view.width.coerceAtLeast(1)
                        val vh = view.height.coerceAtLeast(1)
                        val aapAction = when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> 0
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1
                            MotionEvent.ACTION_MOVE -> 2
                            MotionEvent.ACTION_POINTER_DOWN -> 5
                            MotionEvent.ACTION_POINTER_UP -> 6
                            else -> return@setOnTouchListener false
                        }
                        val pointers = ArrayList<Triple<Int, Int, Int>>(event.pointerCount)
                        for (i in 0 until event.pointerCount) {
                            val sx = ((event.getX(i) / vw) * streamWidth).roundToInt().coerceIn(0, streamWidth)
                            val sy = ((event.getY(i) / vh) * streamHeight).roundToInt().coerceIn(0, streamHeight)
                            pointers.add(Triple(sx, sy, event.getPointerId(i)))
                        }
                        onTouchEvent(aapAction, event.actionIndex, pointers)
                        true
                    }
                }
            }
        )

        // Waiting-for-first-frame overlay (disappears immediately when H.264 frames decode)
        if (telemetry == null || telemetry.decodedFrames == 0L) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(CockpitSurface.copy(alpha = 0.88f))
                    .border(1.dp, AuroraTeal.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 28.dp, vertical = 22.dp)
            ) {
                CircularProgressIndicator(
                    color = AuroraTeal,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = strings.projectionWaitingTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.projectionWaitingBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // Draggable Floating Quick-Control Orb + Automotive Pill Drawer
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(orbOffsetX.roundToInt(), orbOffsetY.roundToInt()) }
                .padding(12.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.Start
            ) {
                // The Draggable Orb
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .alpha(orbAlpha)
                        .clip(CircleShape)
                        .background(CockpitSurface.copy(alpha = 0.92f))
                        .border(1.5.dp, AuroraTeal.copy(alpha = 0.75f), CircleShape)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                lastOrbInteractionMs = System.currentTimeMillis()
                                orbOffsetX = (orbOffsetX + dragAmount.x).coerceAtLeast(0f)
                                orbOffsetY = (orbOffsetY + dragAmount.y).coerceAtLeast(0f)
                            }
                        }
                        .clickable {
                            lastOrbInteractionMs = System.currentTimeMillis()
                            quickMenuExpanded = !quickMenuExpanded
                        }
                        .testTag("floating_quick_orb"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (quickMenuExpanded) Icons.Filled.Close else Icons.Filled.Tune,
                        contentDescription = strings.navCockpit,
                        tint = AuroraTeal,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Expanded Automotive Quick-Control Pill
                AnimatedVisibility(
                    visible = quickMenuExpanded,
                    enter = fadeIn(spring()) + scaleIn(spring()),
                    exit = fadeOut(spring()) + scaleOut(spring())
                ) {
                    ComposeSurface(
                        shape = RoundedCornerShape(20.dp),
                        color = CockpitSurface.copy(alpha = 0.95f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CockpitBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Live FPS / Bitrate / Latency Telemetry Bar
                            if (telemetry != null) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ObsidianBg)
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "${telemetry.fps.roundToInt()} FPS",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = AuroraTeal
                                    )
                                    Text(
                                        text = "${telemetry.bitrateKbps} kbps",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = TextSecondary
                                    )
                                    if (telemetry.latencyMs > 0) {
                                        Text(
                                            text = "${telemetry.latencyMs}ms",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                            color = ChampagneGold
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val isCarBt = config.audioMode == AudioRoutingMode.CAR_BLUETOOTH
                                QuickOrbActionChip(
                                    icon = if (isCarBt) Icons.Filled.BluetoothAudio else Icons.Filled.Speaker,
                                    label = if (isCarBt) strings.audioCarBt else strings.audioDirectPcm,
                                    accent = ChampagneGold,
                                    testTag = "orb_audio_toggle",
                                    onClick = {
                                        lastOrbInteractionMs = System.currentTimeMillis()
                                        onToggleAudioMode()
                                    }
                                )

                                val isNight = telemetry?.isNightModeActive ?: true
                                QuickOrbActionChip(
                                    icon = if (isNight) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                                    label = if (isNight) strings.nightLabel else strings.dayLabel,
                                    accent = AuroraTeal,
                                    testTag = "orb_theme_toggle",
                                    onClick = {
                                        lastOrbInteractionMs = System.currentTimeMillis()
                                        onToggleNightMode()
                                    }
                                )

                                QuickOrbActionChip(
                                    icon = Icons.Filled.AspectRatio,
                                    label = if (config.aspectMode == AspectScaleMode.FILL_WIDE) {
                                        strings.aspectFill
                                    } else {
                                        strings.aspectFit
                                    },
                                    accent = AuroraTeal,
                                    testTag = "orb_aspect_toggle",
                                    onClick = {
                                        lastOrbInteractionMs = System.currentTimeMillis()
                                        onToggleAspectMode()
                                    }
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickOrbActionChip(
                                    icon = Icons.Filled.Dashboard,
                                    label = strings.quickOrbDashboard,
                                    accent = MaterialTheme.colorScheme.onSurface,
                                    testTag = "orb_dashboard_button",
                                    onClick = {
                                        quickMenuExpanded = false
                                        onReturnToDashboard()
                                    }
                                )
                                QuickOrbActionChip(
                                    icon = Icons.Filled.LinkOff,
                                    label = strings.quickOrbDisconnect,
                                    accent = StatusError,
                                    testTag = "orb_disconnect_button",
                                    onClick = {
                                        quickMenuExpanded = false
                                        onDisconnect()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickOrbActionChip(
    icon: ImageVector,
    label: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianBg.copy(alpha = 0.9f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = accent
        )
    }
}
