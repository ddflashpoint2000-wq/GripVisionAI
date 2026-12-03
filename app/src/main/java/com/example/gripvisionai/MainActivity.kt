package com.example.gripvisionai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Category
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

const val OVERLAY_CENTER_X = 0.50f
const val OVERLAY_CENTER_Y = 0.37f
const val OVERLAY_HALF_W = 0.23f
const val OVERLAY_HALF_H = 0.125f

private const val KNUCKLE_LOCK_MS = 1800L
private const val SELECT_HIGHLIGHT_MS = 180L
private const val LOAD_UP_DURATION_MS = 6700L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                GripVisionApp()
            }
        }
    }
}

// ==========================================
// 1. DOMAIN MODELS & GRIP PRESETS
// ==========================================

enum class AiAnalysisMode(val label: String, val badge: String) {
    ONLINE_GEMINI("Online AI (Gemini Vision)", "ONLINE AI"),
    OFFLINE_MEDIAPIPE("Offline AI (On-Device)", "OFFLINE AI")
}

enum class GripSport(val label: String, val subtitle: String) {
    TENNIS("TENNIS", "Serve • Volley • Groundstrokes"),
    PADEL("PADEL", "Serve • Smash • Volley • Groundstrokes"),
    PICKLEBALL("PICKLEBALL", "Serve • Forehand • Backhand")
}

enum class StrokeType(val label: String) {
    SERVE("Serve"),
    VOLLEY("Volley"),
    SMASH("Smash / Overhead"),
    FOREHAND("Forehand"),
    BACKHAND("Backhand")
}

enum class BackhandStyle(val label: String) {
    ONE_HANDED("1H"),
    TWO_HANDED("2H")
}

enum class AppFlowStep {
    LOAD_UP,
    HAND_SELECTION,
    SPORT_SELECTION,
    STROKE_SELECTION,
    SHOT_SELECTION,
    GRIP_PREVIEW,
    CAMERA_CAPTURE,
    AI_GRIP_RESULT
}

enum class CaptureStage(val stepNumber: Int, val title: String, val prompt: String) {
    HANDLE_PICTURE(
        stepNumber = 1,
        title = "Step 1 • Handle Butt",
        prompt = "Align Bevel 1 at top & snap the handle butt."
    ),
    HAND_SPOT_CHECK(
        stepNumber = 2,
        title = "Step 2 • Bring Hand Into Camera",
        prompt = "Hold your base knuckle in the center dock as it pulses closer."
    ),
    HAND_ON_HANDLE_PICTURE(
        stepNumber = 3,
        title = "Step 3 • Target Bevel",
        prompt = "Move your base knuckle to the target bevel to auto-snap."
    ),
    FINAL_GRIP_PICTURE(
        stepNumber = 4,
        title = "Step 4 • Racket & Hand Grip",
        prompt = "Put your hand and racket together in grip & snap for AI check."
    )
}

data class GripTarget(
    val gripName: String,
    val targetBevel: Int,
    val supportTargetBevel: Int? = null,
    val bevelColor: Color,
    val shortInstruction: String,
    val fullGripInfo: String
)

data class GripAuditResult(
    val score: Int,
    val detectedBevel: Int?,
    val detectedSupportBevel: Int?,
    val detectedGripLabel: String,
    val handDetected: Boolean,
    val bothHandsDetected: Boolean,
    val sourceEngine: String,
    val headline: String,
    val detail: String
)

val BEVEL_COLORS: Map<Int, Color> = mapOf(
    1 to Color(0xFFFF5252),
    2 to Color(0xFF00FF88),
    3 to Color(0xFF00E5FF),
    4 to Color(0xFFFFD740),
    5 to Color(0xFFE040FB),
    6 to Color(0xFFFF6E40),
    7 to Color(0xFF69F0AE),
    8 to Color(0xFF40C4FF)
)

val DOMINANT_HAND_COLOR = Color(0xFF00FF88)
val SUPPORT_HAND_COLOR = Color(0xFF00E5FF)

object AppBackgrounds {
    @DrawableRes val LoadUpStadium = R.drawable.bg_futuristic_stadium
    @DrawableRes val TennisCourt = R.drawable.bg_court_tennis
    @DrawableRes val PadelCourt = R.drawable.bg_court_pickleball
    @DrawableRes val PickleballCourt = R.drawable.bg_court_padel

    @DrawableRes
    fun forSport(sport: GripSport): Int = when (sport) {
        GripSport.TENNIS -> TennisCourt
        GripSport.PADEL -> PadelCourt
        GripSport.PICKLEBALL -> PickleballCourt
    }
}

private fun triggerVibrationPulse(context: Context, durationMs: Long = 35L, amplitude: Int = 140) {
    try {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator?.hasVibrator() == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createOneShot(
                    durationMs,
                    amplitude.coerceIn(1, 255)
                )
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    } catch (_: Exception) {
    }
}

@Composable
fun FuturisticCourtBackdrop(
    @DrawableRes imageRes: Int,
    scrimAlpha: Float = 0.62f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070B0E))
    ) {
        Image(
            painter = painterResource(id = imageRes),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF070B0E).copy(alpha = (scrimAlpha + 0.10f).coerceAtMost(0.92f)),
                            Color(0xFF070B0E).copy(alpha = scrimAlpha),
                            Color(0xFF070B0E).copy(alpha = (scrimAlpha + 0.14f).coerceAtMost(0.94f))
                        )
                    )
                )
        )
        content()
    }
}

fun getStrokesFor(sport: GripSport): List<StrokeType> {
    return when (sport) {
        GripSport.TENNIS -> listOf(
            StrokeType.SERVE,
            StrokeType.VOLLEY,
            StrokeType.FOREHAND,
            StrokeType.BACKHAND
        )
        GripSport.PADEL -> listOf(
            StrokeType.SERVE,
            StrokeType.SMASH,
            StrokeType.VOLLEY,
            StrokeType.FOREHAND,
            StrokeType.BACKHAND
        )
        GripSport.PICKLEBALL -> listOf(
            StrokeType.SERVE,
            StrokeType.FOREHAND,
            StrokeType.BACKHAND
        )
    }
}

fun getShotsFor(sport: GripSport, stroke: StrokeType): List<String> {
    return when (sport) {
        GripSport.PICKLEBALL -> when (stroke) {
            StrokeType.SERVE -> listOf("Drop Serve", "Volley Serve", "Deep Lob Serve")
            StrokeType.VOLLEY -> listOf("Punch Volley", "Block / Reset", "Roll Volley")
            StrokeType.SMASH -> listOf("Overhead Put-Away")
            StrokeType.FOREHAND -> listOf("Drive", "Third-Shot Drop", "Roll Volley")
            StrokeType.BACKHAND -> listOf("Dink", "Block / Reset", "Backhand Drive")
        }
        GripSport.PADEL -> when (stroke) {
            StrokeType.SERVE -> listOf("Underhand Serve", "Wall Serve", "Slice Serve")
            StrokeType.SMASH -> listOf(
                "Flat Smash (Por 4)",
                "Kick Smash (Por 3)",
                "Bandeja",
                "Víbora",
                "Rulo / Gancho"
            )
            StrokeType.VOLLEY -> listOf(
                "Forehand Volley",
                "Backhand Volley",
                "Block / Low Volley"
            )
            StrokeType.FOREHAND -> listOf("Bajada / Drive", "Chiquita", "Lob (Globo)")
            StrokeType.BACKHAND -> listOf("Glass Exit", "Backhand Chiquita", "Backhand Lob")
        }
        GripSport.TENNIS -> when (stroke) {
            StrokeType.SERVE -> listOf("Flat Serve", "Slice Serve", "Kick Serve")
            StrokeType.VOLLEY -> listOf(
                "Forehand Volley",
                "Backhand Volley",
                "Half / Drop Volley"
            )
            StrokeType.SMASH -> listOf("Overhead Smash")
            StrokeType.FOREHAND -> listOf("Topspin Drive", "Inside-Out", "Approach")
            StrokeType.BACKHAND -> listOf("Topspin Backhand", "Slice Backhand", "Block Return")
        }
    }
}

fun getGripTarget(
    sport: GripSport,
    stroke: StrokeType,
    shotName: String,
    backhandStyle: BackhandStyle,
    isLeftHanded: Boolean
): GripTarget {
    val playerSide = if (isLeftHanded) "Left-Handed" else "Right-Handed"
    val anchorLabel = if (isLeftHanded) "left" else "right"
    val topHandLabel = if (isLeftHanded) "right" else "left"

    return when (sport) {
        GripSport.TENNIS -> when (stroke) {
            StrokeType.SERVE -> GripTarget(
                gripName = "Continental",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Tennis Continental (Bevel 2) for $shotName: Natural wrist/forearm pronation and clean spin."
            )
            StrokeType.VOLLEY -> GripTarget(
                gripName = "Continental Volley",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Keep your $anchorLabel index base knuckle on Bevel 2 for volleys.",
                fullGripInfo = "Tennis Continental Volley (Bevel 2) for $shotName: Firm wrist angle with no grip change between forehand and backhand volleys."
            )
            StrokeType.SMASH -> GripTarget(
                gripName = "Continental",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Tennis Overhead Smash (Bevel 2): Same pronation mechanics as the serve."
            )
            StrokeType.FOREHAND -> GripTarget(
                gripName = "Semi-Western",
                targetBevel = 4,
                bevelColor = BEVEL_COLORS.getValue(4),
                shortInstruction = "Rotate your $anchorLabel index base knuckle onto Bevel 4.",
                fullGripInfo = "Tennis Semi-Western (Bevel 4) for $shotName: Closed face angle for heavy topspin and net clearance."
            )
            StrokeType.BACKHAND -> when (backhandStyle) {
                BackhandStyle.ONE_HANDED -> GripTarget(
                    gripName = "1H Eastern Backhand",
                    targetBevel = 1,
                    bevelColor = BEVEL_COLORS.getValue(1),
                    shortInstruction = "Place your $anchorLabel index base knuckle on top Bevel 1.",
                    fullGripInfo = "Tennis 1H Eastern Backhand ($playerSide, Bevel 1) for$shotName: Firms up the wrist behind the ball."
                )
                BackhandStyle.TWO_HANDED -> GripTarget(
                    gripName = "2H Backhand (Bevel 2 + 7)",
                    targetBevel = 2,
                    supportTargetBevel = 7,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "$playerSide: Green ($anchorLabel) on Bevel 2, Cyan ($topHandLabel) on Bevel 7.",
                    fullGripInfo = "Tennis 2H Backhand ($playerSide) for$shotName: Bottom $anchorLabel hand on Continental (Bevel 2) + top$topHandLabel hand on Bevel 7/6."
                )
            }
        }
        GripSport.PADEL -> when (stroke) {
            StrokeType.SERVE -> GripTarget(
                gripName = "Continental Hammer",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Padel Continental (Bevel 2) for $shotName: Controlled hammer swing at or below waist height."
            )
            StrokeType.SMASH -> when {
                shotName.contains("Kick", ignoreCase = true) ||
                    shotName.contains("Por 3", ignoreCase = true) ||
                    shotName.contains("Rulo", ignoreCase = true) -> GripTarget(
                    gripName = "Eastern Backhand / Continental",
                    targetBevel = 1,
                    bevelColor = BEVEL_COLORS.getValue(1),
                    shortInstruction = "Shift $anchorLabel index base knuckle toward Bevel 1 for topspin kick.",
                    fullGripInfo = "Padel $shotName (Bevel 1–2): Slight shift toward Eastern Backhand kicks the ball over the side wall or fence."
                )
                else -> GripTarget(
                    gripName = "Continental Overhead",
                    targetBevel = 2,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                    fullGripInfo = "Padel $shotName (Bevel 2): Continental hammer grip gives clean slice on Bandeja/Víbora and power on Flat Smash."
                )
            }
            StrokeType.VOLLEY -> GripTarget(
                gripName = "Continental Volley",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Keep your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Padel Volley (Bevel 2) for $shotName: Hammer grip keeps the face compact and punchy."
            )
            StrokeType.FOREHAND -> GripTarget(
                gripName = "Continental / Eastern",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Padel Forehand (Bevel 2) for $shotName: Neutral hammer grip for quick wall/net transitions."
            )
            StrokeType.BACKHAND -> when (backhandStyle) {
                BackhandStyle.ONE_HANDED -> GripTarget(
                    gripName = "1H Continental Backhand",
                    targetBevel = 2,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "Keep your $anchorLabel index base knuckle on Bevel 2.",
                    fullGripInfo = "Padel 1H Backhand ($playerSide, Bevel 2) for$shotName: Relaxed wrist for wall exits and volleys."
                )
                BackhandStyle.TWO_HANDED -> GripTarget(
                    gripName = "2H Backhand (Bevel 2 + 7)",
                    targetBevel = 2,
                    supportTargetBevel = 7,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "$playerSide: Green ($anchorLabel) on Bevel 2, Cyan ($topHandLabel) on Bevel 7.",
                    fullGripInfo = "Padel 2H Backhand ($playerSide) for$shotName: Bottom $anchorLabel knuckle on Bevel 2 and top$topHandLabel knuckle on Bevel 7."
                )
            }
        }
        GripSport.PICKLEBALL -> when (stroke) {
            StrokeType.SERVE -> GripTarget(
                gripName = "Continental",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Pickleball Continental (Bevel 2) for $shotName: Neutral paddle face and smooth upward swing."
            )
            StrokeType.VOLLEY -> GripTarget(
                gripName = "Continental Volley",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Pickleball Volley (Bevel 2) for $shotName: Fast kitchen-line resets and blocks."
            )
            StrokeType.SMASH -> GripTarget(
                gripName = "Continental Overhead",
                targetBevel = 2,
                bevelColor = BEVEL_COLORS.getValue(2),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                fullGripInfo = "Pickleball Overhead Smash (Bevel 2): Crisp downward angle."
            )
            StrokeType.FOREHAND -> GripTarget(
                gripName = "Eastern Forehand",
                targetBevel = 3,
                bevelColor = BEVEL_COLORS.getValue(3),
                shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 3.",
                fullGripInfo = "Pickleball Eastern Forehand (Bevel 3) for $shotName: Solid sweet-spot contact and lift."
            )
            StrokeType.BACKHAND -> when (backhandStyle) {
                BackhandStyle.ONE_HANDED -> GripTarget(
                    gripName = "1H Continental Backhand",
                    targetBevel = 2,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "Place your $anchorLabel index base knuckle on Bevel 2.",
                    fullGripInfo = "Pickleball 1H Backhand ($playerSide, Bevel 2) for$shotName: Steady control for dinks, blocks, and resets."
                )
                BackhandStyle.TWO_HANDED -> GripTarget(
                    gripName = "2H Backhand (Bevel 2 + 7)",
                    targetBevel = 2,
                    supportTargetBevel = 7,
                    bevelColor = BEVEL_COLORS.getValue(2),
                    shortInstruction = "$playerSide: Green ($anchorLabel) on Bevel 2, Cyan ($topHandLabel) on Bevel 7.",
                    fullGripInfo = "Pickleball 2H Backhand ($playerSide) for$shotName: Bottom $anchorLabel knuckle on Bevel 2 and top$topHandLabel knuckle on Bevel 7."
                )
            }
        }
    }
}

fun bevelToGripName(bevel: Int): String = when (bevel) {
    1 -> "Eastern Backhand (Bevel 1)"
    2 -> "Continental (Bevel 2)"
    3 -> "Eastern Forehand (Bevel 3)"
    4 -> "Semi-Western Forehand (Bevel 4)"
    5 -> "Western Forehand (Bevel 5)"
    6 -> "2H Top-Hand Semi-Western (Bevel 6)"
    7 -> "2H Top-Hand Eastern (Bevel 7)"
    8 -> "Extreme / Opposite Continental (Bevel 8)"
    else -> "Bevel $bevel"
}

data class SmoothedPoint(
    val x: Float,
    val y: Float,
    val z: Float = 0f
)

data class TrackedHand(
    val landmarks: List<SmoothedPoint>,
    val isLeftDetected: Boolean?
)

data class HandTrackingState(
    val hands: List<TrackedHand> = emptyList(),
    val isHandVisible: Boolean = false
)

data class HandPair(
    val anchorHand: TrackedHand?,
    val supportHand: TrackedHand?
)

fun resolveHandPair(hands: List<TrackedHand>, isLeftHanded: Boolean): HandPair {
    if (hands.isEmpty()) return HandPair(anchorHand = null, supportHand = null)
    if (hands.size == 1) {
        return HandPair(anchorHand = hands.first(), supportHand = null)
    }

    val anchorIndex = hands.indexOfFirst { hand: TrackedHand ->
        hand.isLeftDetected != null && hand.isLeftDetected == isLeftHanded
    }.let { idx: Int -> if (idx >= 0) idx else 0 }

    val supportIndex = if (anchorIndex == 0) 1 else 0
    return HandPair(
        anchorHand = hands[anchorIndex],
        supportHand = hands[supportIndex]
    )
}

fun estimateBevelFromNormalizedPoint(
    point: SmoothedPoint,
    isLeftHanded: Boolean,
    centerX: Float = OVERLAY_CENTER_X,
    centerY: Float = OVERLAY_CENTER_Y
): Int {
    val dx = point.x - centerX
    val dy = point.y - centerY
    val rad = atan2(dx.toDouble(), (-dy).toDouble())
    var cwDeg = Math.toDegrees(rad)
    if (cwDeg < 0.0) cwDeg += 360.0

    val slot = ((cwDeg / 45.0).roundToInt()) % 8
    return if (!isLeftHanded) {
        slot + 1
    } else {
        ((8 - slot) % 8) + 1
    }
}

fun circularBevelDistance(bevelA: Int, bevelB: Int): Int {
    val diff = abs(bevelA - bevelB) % 8
    return minOf(diff, 8 - diff)
}

fun scoreBevelMatch(detectedBevel: Int, targetBevel: Int): Int {
    return when (circularBevelDistance(detectedBevel, targetBevel)) {
        0 -> 96
        1 -> 72
        2 -> 46
        3 -> 26
        else -> 15
    }
}

fun buttCapBevelPosition(
    bevel: Int,
    isLeftHanded: Boolean,
    centerX: Float,
    centerY: Float,
    halfW: Float,
    halfH: Float
): Offset {
    val b = bevel.coerceIn(1, 8)
    val slot = if (!isLeftHanded) (b - 1) else ((8 - (b - 1)) % 8)

    val cornerX = halfW * 0.72f
    val cornerY = halfH * 0.72f

    return when (slot) {
        0 -> Offset(centerX, centerY - halfH)
        1 -> Offset(centerX + cornerX, centerY - cornerY)
        2 -> Offset(centerX + halfW, centerY)
        3 -> Offset(centerX + cornerX, centerY + cornerY)
        4 -> Offset(centerX, centerY + halfH)
        5 -> Offset(centerX - cornerX, centerY + cornerY)
        6 -> Offset(centerX - halfW, centerY)
        else -> Offset(centerX - cornerX, centerY - cornerY)
    }
}

// ==========================================
// 2. ONLINE GEMINI MULTIMODAL GRIP ANALYZER
// ==========================================

object OnlineGeminiGripAnalyzer {
    suspend fun analyze(
        handleBitmap: Bitmap?,
        handInGripBitmap: Bitmap?,
        finalGripBitmap: Bitmap?,
        sport: GripSport,
        stroke: StrokeType,
        shotName: String,
        target: GripTarget,
        isLeftHanded: Boolean,
        isTwoHandedBackhand: Boolean
    ): Result<GripAuditResult> = withContext(Dispatchers.IO) {
        runCatching {
            val model = Firebase.ai(backend = GenerativeBackend.googleAI())
                .generativeModel("gemini-3.5-flash")

            val dominantSide = if (isLeftHanded) "Left-Handed" else "Right-Handed"
            val topHandSide = if (isLeftHanded) "Right" else "Left"
            val dominantHandWord = if (isLeftHanded) "Left" else "Right"

            val promptText = """
                You are an expert racket/paddle grip coach analyzing up to 3 photos of a player's grip.
                Be completely honest and strict—do NOT inflate scores if the grip is wrong or unclear.

                Context:
                - Player Dominant Hand: $dominantSide (Bevel 1 is top 12 o'clock; bevels 1..8 go clockwise for Right-Handed and counter-clockwise for Left-Handed)
                - Sport: ${sport.label}
                - Stroke: ${stroke.label} (${if (isTwoHandedBackhand) "Two-Handed 2H" else "One-Handed 1H"})
                - Shot: $shotName
                - Target Grip: ${target.gripName}
                - Target Primary Bevel (index base knuckle of $dominantHandWord hand): Bevel ${target.targetBevel}${if (isTwoHandedBackhand) " - Target Support Top Hand ($topHandSide index base knuckle): Bevel${target.supportTargetBevel ?: 7} (or Bevel 6)" else ""}

                Photos attached in order:
                1. Handle reference photo (if provided)
                2. Hand holding the grip photo (if provided)
                3. Final grip photo

                Inspect the actual position of the player's index finger base knuckle (MCP joint) on the octagonal handle/butt-cap.
                For example, if the target is Continental (Bevel 2) but the player is holding Semi-Western (Bevel 4), report detectedBevel=4 and a low score (~40-50).
                If the hand/knuckle is too blurry or hidden to tell honestly, set handDetected=false and score=0.

                Respond ONLY with raw valid JSON (no markdown fences):
                {
                  "score": <0..100 integer>,
                  "detectedBevel": <1..8 integer or null>,
                  "detectedSupportBevel": <1..8 integer or null>,
                  "detectedGripLabel": "<e.g. Semi-Western Forehand (Bevel 4)>",
                  "handDetected": <true or false>,
                  "bothHandsDetected": <true or false>,
                  "headline": "<short verdict with score>",
                  "detail": "<2 concise sentences stating what grip/bevel you actually see and how to adjust>"
                }
            """.trimIndent()

            val requestContent = content {
                handleBitmap?.let { image(scaleDownForUpload(it)) }
                handInGripBitmap?.let { image(scaleDownForUpload(it)) }
                finalGripBitmap?.let { image(scaleDownForUpload(it)) }
                text(promptText)
            }

            val response = model.generateContent(requestContent)
            val raw = response.text?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                ?: error("Empty Gemini response")

            val json = JSONObject(raw)
            val score = json.optInt("score", 0).coerceIn(0, 100)
            val detectedBevel = if (json.isNull("detectedBevel")) null else json.optInt("detectedBevel")
            val detectedSupportBevel =
                if (json.isNull("detectedSupportBevel")) null else json.optInt("detectedSupportBevel")
            val detectedGripLabel = json.optString("detectedGripLabel", "Unknown Grip")
            val handDetected = json.optBoolean("handDetected", detectedBevel != null)
            val bothHandsDetected = json.optBoolean("bothHandsDetected", detectedSupportBevel != null)
            val headline = json.optString("headline", "$score% — $detectedGripLabel")
            val detail = json.optString("detail", "Online AI grip check completed.")

            GripAuditResult(
                score = score,
                detectedBevel = detectedBevel,
                detectedSupportBevel = detectedSupportBevel,
                detectedGripLabel = detectedGripLabel,
                handDetected = handDetected,
                bothHandsDetected = bothHandsDetected,
                sourceEngine = "Online AI (Gemini Vision)",
                headline = headline,
                detail = detail
            )
        }
    }

    private fun scaleDownForUpload(src: Bitmap, maxDim: Int = 768): Bitmap {
        val largest = maxOf(src.width, src.height)
        if (largest <= maxDim) return src
        val scale = maxDim.toFloat() / largest.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * scale).roundToInt(),
            (src.height * scale).roundToInt(),
            true
        )
    }
}

// ==========================================
// 3. OFFLINE MEDIAPIPE TRACKER (ANTI-GUESSING)
// ==========================================

class GripHandTracker(
    context: Context,
    private val baseAlpha: Float = 0.58f,
    private val maxStepJump: Float = 0.22f,
    private val onHandUpdated: (HandTrackingState) -> Unit
) {
    @Volatile
    var captureNextFrame: Boolean = false

    @Volatile
    var runLiveHandDetection: Boolean = false

    @Volatile
    var maxHandsToTrack: Int = 1

    @Volatile
    var onFrameCaptured: ((Bitmap) -> Unit)? = null

    private var handLandmarker: HandLandmarker? = null
    private var smoothedSlots: MutableList<List<SmoothedPoint>> = mutableListOf()

    init {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.32f)
                .setMinHandPresenceConfidence(0.32f)
                .setMinTrackingConfidence(0.35f)
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun processFrame(imageProxy: ImageProxy) {
        var rotatedBitmap: Bitmap? = null
        try {
            val wantCapture = captureNextFrame
            val wantLive = runLiveHandDetection
            if (!wantCapture && !wantLive) return

            val rawBitmap = imageProxyToBitmap(imageProxy) ?: return
            val rotation = imageProxy.imageInfo.rotationDegrees.toFloat()
            rotatedBitmap = if (rotation != 0f) {
                val matrix = Matrix().apply { postRotate(rotation) }
                Bitmap.createBitmap(
                    rawBitmap,
                    0,
                    0,
                    rawBitmap.width,
                    rawBitmap.height,
                    matrix,
                    true
                ).also {
                    if (it != rawBitmap && !rawBitmap.isRecycled) rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            val frameForCapture = rotatedBitmap
            if (wantCapture) {
                captureNextFrame = false
                val snapCopy = frameForCapture.copy(Bitmap.Config.ARGB_8888, false)
                onFrameCaptured?.invoke(snapCopy)
            }

            if (wantLive) {
                val detected = detectHandsInBitmap(frameForCapture, maxHandsToTrack)
                if (detected.isNotEmpty()) {
                    val updatedSlots: MutableList<List<SmoothedPoint>> = mutableListOf()
                    val smoothedHands: List<TrackedHand> = detected.mapIndexed { idx: Int, hand: TrackedHand ->
                        val prev: List<SmoothedPoint>? = smoothedSlots.getOrNull(idx)
                        val sm: List<SmoothedPoint> = smoothPoints(hand.landmarks, prev)
                        updatedSlots.add(sm)
                        TrackedHand(landmarks = sm, isLeftDetected = hand.isLeftDetected)
                    }
                    smoothedSlots = updatedSlots
                    onHandUpdated(HandTrackingState(hands = smoothedHands, isHandVisible = true))
                } else {
                    onHandUpdated(HandTrackingState(hands = emptyList(), isHandVisible = false))
                }
            }
        } catch (e: Exception) {
            captureNextFrame = false
            e.printStackTrace()
        } finally {
            if (rotatedBitmap != null && !rotatedBitmap.isRecycled) {
                rotatedBitmap.recycle()
            }
            imageProxy.close()
        }
    }

    private fun detectHandsInBitmap(bitmap: Bitmap, maxHands: Int): List<TrackedHand> {
        val landmarker = handLandmarker ?: return emptyList()
        val candidates = buildDetectionCandidates(bitmap)

        try {
            for (candidate in candidates) {
                try {
                    val mpImage = BitmapImageBuilder(candidate).build()
                    val res = landmarker.detect(mpImage)
                    val rawHands = res.landmarks().take(maxHands.coerceIn(1, 2))
                    if (rawHands.isNotEmpty()) {
                        val handednessLists: List<List<Category>> = res.handednesses()
                        return rawHands.mapIndexed { idx, lmList ->
                            val label = handednessLists.getOrNull(idx)?.firstOrNull()?.categoryName()?.lowercase()
                            val isLeft = when {
                                label == null -> null
                                label.contains("left") -> true
                                label.contains("right") -> false
                                else -> null
                            }
                            TrackedHand(
                                landmarks = lmList.map { lm -> SmoothedPoint(lm.x(), lm.y(), lm.z()) },
                                isLeftDetected = isLeft
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } finally {
            for (candidate in candidates) {
                if (candidate !== bitmap && !candidate.isRecycled) {
                    candidate.recycle()
                }
            }
        }
        return emptyList()
    }

    private fun buildDetectionCandidates(source: Bitmap): List<Bitmap> {
        val list = mutableListOf<Bitmap>()
        list.add(source)

        val boosted = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(boosted)
        val cm = ColorMatrix().apply {
            setScale(1.15f, 1.15f, 1.15f, 1f)
        }
        val paint = AndroidPaint().apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        list.add(boosted)

        return list
    }

    private fun smoothPoints(
        raw: List<SmoothedPoint>,
        prev: List<SmoothedPoint>?
    ): List<SmoothedPoint> {
        if (prev == null || prev.size != raw.size) return raw
        return raw.mapIndexed { idx: Int, cur: SmoothedPoint ->
            val p: SmoothedPoint = prev[idx]
            val dx = cur.x - p.x
            val dy = cur.y - p.y
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

            val clampedX = if (dist > maxStepJump && dist > 0f) p.x + (dx / dist) * maxStepJump else cur.x
            val clampedY = if (dist > maxStepJump && dist > 0f) p.y + (dy / dist) * maxStepJump else cur.y

            val speedFactor = (dist / 0.08f).coerceIn(0.5f, 1.4f)
            val alpha = (baseAlpha * speedFactor).coerceIn(0.28f, 0.78f)

            SmoothedPoint(
                x = alpha * clampedX + (1f - alpha) * p.x,
                y = alpha * clampedY + (1f - alpha) * p.y,
                z = alpha * cur.z + (1f - alpha) * p.z
            )
        }
    }

    fun resetSmoothing() {
        smoothedSlots.clear()
    }

    fun analyzeGripBitmapsOffline(
        bitmaps: List<Bitmap>,
        target: GripTarget,
        isLeftHanded: Boolean,
        isTwoHandedBackhand: Boolean,
        shotName: String,
        fallbackNotice: String? = null
    ): GripAuditResult {
        val engineLabel = fallbackNotice ?: "Offline AI (On-Device)"
        val landmarker = handLandmarker
        if (landmarker == null) {
            return GripAuditResult(
                score = 0,
                detectedBevel = null,
                detectedSupportBevel = null,
                detectedGripLabel = "Offline Model Unavailable",
                handDetected = false,
                bothHandsDetected = false,
                sourceEngine = engineLabel,
                headline = "Offline Tracker Unavailable",
                detail = "Could not load hand_landmarker.task."
            )
        }

        return try {
            val maxHands = if (isTwoHandedBackhand) 2 else 1
            var bestTrackedHands: List<TrackedHand> = emptyList()

            for (bmp in bitmaps.asReversed()) {
                val found = detectHandsInBitmap(bmp, maxHands)
                if (found.isNotEmpty()) {
                    bestTrackedHands = found
                    if (!isTwoHandedBackhand || found.size >= 2) break
                }
            }

            if (bestTrackedHands.isEmpty()) {
                onHandUpdated(HandTrackingState(emptyList(), false))
                return GripAuditResult(
                    score = 0,
                    detectedBevel = null,
                    detectedSupportBevel = null,
                    detectedGripLabel = "Unclear View — Not Guessing",
                    handDetected = false,
                    bothHandsDetected = false,
                    sourceEngine = engineLabel,
                    headline = "Unclear View — Retake Final Pic",
                    detail = "Offline AI could not lock onto your index base knuckle cleanly, so it refused to guess. Step back slightly or use a 3/4 angle showing both your knuckle and the butt cap, or switch to Online AI."
                )
            }

            onHandUpdated(HandTrackingState(hands = bestTrackedHands, isHandVisible = true))

            val pair = resolveHandPair(bestTrackedHands, isLeftHanded)
            val anchor = pair.anchorHand ?: bestTrackedHands.first()
            val anchorKnuckle = anchor.landmarks.getOrNull(5)
                ?: return GripAuditResult(
                    score = 0,
                    detectedBevel = null,
                    detectedSupportBevel = null,
                    detectedGripLabel = "Knuckle Not Found",
                    handDetected = false,
                    bothHandsDetected = false,
                    sourceEngine = engineLabel,
                    headline = "Base Knuckle Not Visible",
                    detail = "Retake the final grip photo with your index base knuckle clearly visible on the handle."
                )

            val detectedAnchorBevel = estimateBevelFromNormalizedPoint(
                point = anchorKnuckle,
                isLeftHanded = isLeftHanded
            )
            val detectedAnchorGrip = bevelToGripName(detectedAnchorBevel)
            val anchorScore = scoreBevelMatch(detectedAnchorBevel, target.targetBevel)
            val handLabel = if (isLeftHanded) "left" else "right"
            val topHandLabel = if (isLeftHanded) "right" else "left"

            if (isTwoHandedBackhand) {
                val support = pair.supportHand
                val supportKnuckle = support?.landmarks?.getOrNull(5)
                val hasSecond = supportKnuckle != null
                val supportTarget = target.supportTargetBevel ?: 7

                if (!hasSecond) {
                    val partialScore = (anchorScore * 0.50f).roundToInt().coerceIn(20, 55)
                    GripAuditResult(
                        score = partialScore,
                        detectedBevel = detectedAnchorBevel,
                        detectedSupportBevel = null,
                        detectedGripLabel = "$detectedAnchorGrip (2nd hand missing)",
                        handDetected = true,
                        bothHandsDetected = false,
                        sourceEngine = engineLabel,
                        headline = "$partialScore% — Only 1 Hand Detected (Need 2H)",
                        detail = "Bottom $handLabel knuckle is on Bevel $detectedAnchorBevel ($detectedAnchorGrip; target Bevel ${target.targetBevel}), but your top $topHandLabel hand wasn't visible. Retake the final photo showing both base knuckles."
                    )
                } else {
                    val detectedSupportBevel = estimateBevelFromNormalizedPoint(
                        point = supportKnuckle!!,
                        isLeftHanded = isLeftHanded
                    )
                    val supportScore = maxOf(
                        scoreBevelMatch(detectedSupportBevel, supportTarget),
                        scoreBevelMatch(detectedSupportBevel, 6)
                    )
                    val combinedScore = ((anchorScore * 0.55f) + (supportScore * 0.45f))
                        .roundToInt()
                        .coerceIn(15, 96)

                    val statusTitle = when {
                        combinedScore >= 90 -> "$combinedScore% — Locked ${target.gripName}"
                        combinedScore >= 70 -> "$combinedScore% — Close to ${target.gripName}"
                        else -> "$combinedScore% — Wrong 2H Grip Detected"
                    }

                    GripAuditResult(
                        score = combinedScore,
                        detectedBevel = detectedAnchorBevel,
                        detectedSupportBevel = detectedSupportBevel,
                        detectedGripLabel = "Bottom: Bevel $detectedAnchorBevel • Top: Bevel $detectedSupportBevel",
                        handDetected = true,
                        bothHandsDetected = true,
                        sourceEngine = engineLabel,
                        headline = statusTitle,
                        detail = "Bottom $handLabel knuckle on Bevel $detectedAnchorBevel (target Bevel ${target.targetBevel}); top $topHandLabel knuckle on Bevel $detectedSupportBevel (target Bevel 7/6) for $shotName."
                    )
                }
            } else {
                val statusTitle = when {
                    anchorScore >= 90 -> "$anchorScore% — Correct ${target.gripName}"
                    anchorScore >= 70 -> "$anchorScore% — 1 Bevel Off (${target.gripName})"
                    else -> "$anchorScore% — Detected $detectedAnchorGrip"
                }

                val coachingTip = if (anchorScore >= 90) {
                    "Your $handLabel index base knuckle is aligned on Bevel ${target.targetBevel} for $shotName."
                } else {
                    "Detected $detectedAnchorGrip instead of ${target.gripName} (Bevel ${target.targetBevel}). Rotate your $handLabel index base knuckle from Bevel $detectedAnchorBevel to Bevel ${target.targetBevel}."
                }

                GripAuditResult(
                    score = anchorScore,
                    detectedBevel = detectedAnchorBevel,
                    detectedSupportBevel = null,
                    detectedGripLabel = detectedAnchorGrip,
                    handDetected = true,
                    bothHandsDetected = false,
                    sourceEngine = engineLabel,
                    headline = statusTitle,
                    detail = coachingTip
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            GripAuditResult(
                score = 0,
                detectedBevel = null,
                detectedSupportBevel = null,
                detectedGripLabel = "Analysis Error",
                handDetected = false,
                bothHandsDetected = false,
                sourceEngine = engineLabel,
                headline = "Could Not Analyze Photo",
                detail = "Please retake the final photo with clear lighting on your hand and handle."
            )
        }
    }

    fun close() {
        handLandmarker?.close()
        handLandmarker = null
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        return when (image.format) {
            ImageFormat.JPEG -> {
                val buffer = image.planes[0].buffer
                buffer.rewind()
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            ImageFormat.YUV_420_888 -> yuv420ToBitmap(image)
            else -> null
        }
    }

    private fun yuv420ToBitmap(image: ImageProxy): Bitmap? {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val ySize = yPlane.buffer.remaining()
        val uSize = uPlane.buffer.remaining()
        val vSize = vPlane.buffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yPlane.buffer.get(nv21, 0, ySize)
        vPlane.buffer.get(nv21, ySize, vSize)
        uPlane.buffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, width, height), 85, out)
        val jpegBytes = out.toByteArray()
        return BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
    }
}

// ==========================================
// 4. LOAD-UP, HAND, SPORT, STROKE, SHOT & PREVIEW SCREENS
// ==========================================

@Composable
fun LoadUpScreen(
    onContinue: () -> Unit
) {
    LaunchedEffect(Unit) {
        delay(LOAD_UP_DURATION_MS)
        onContinue()
    }

    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.LoadUpStadium,
        scrimAlpha = 0.56f
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "GripVision AI",
                color = Color(0xFF00FF88),
                fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Tennis • Padel • Pickleball Grip Telemetry",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            CircularProgressIndicator(
                color = Color(0xFF00FF88),
                strokeWidth = 3.dp,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedButton(
                onClick = onContinue,
                shape = CircleShape,
                border = BorderStroke(1.dp, Color(0xFF00FF88).copy(alpha = 0.6f))
            ) {
                Text(
                    text = "START →",
                    color = Color(0xFF00FF88),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun AiModeToggleRow(
    aiMode: AiAnalysisMode,
    onSelectAiMode: (AiAnalysisMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AiAnalysisMode.entries.forEach { mode ->
            val selected = aiMode == mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .background(
                        color = if (selected) Color(0xFF00E5FF) else Color(0xCC121A1E),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectAiMode(mode) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mode.badge,
                    color = if (selected) Color.Black else Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun DominantHandSelectionScreen(
    aiMode: AiAnalysisMode,
    onSelectAiMode: (AiAnalysisMode) -> Unit,
    onSelectHand: (isLeftHanded: Boolean) -> Unit
) {
    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.TennisCourt,
        scrimAlpha = 0.65f
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "GripVision AI",
                    color = Color(0xFF00FF88),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Select Your Dominant Hand",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(30.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    HandChoiceCard(
                        title = "LEFT\nHANDED",
                        onClick = { onSelectHand(true) },
                        modifier = Modifier.weight(1f)
                    )

                    HandChoiceCard(
                        title = "RIGHT\nHANDED",
                        onClick = { onSelectHand(false) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                Text(
                    text = "AI Analysis Mode",
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                AiModeToggleRow(
                    aiMode = aiMode,
                    onSelectAiMode = onSelectAiMode
                )
            }
        }
    }
}

@Composable
private fun HandChoiceCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .height(180.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xDF0A0F12)),
        border = BorderStroke(1.5.dp, Color(0xFF28333A))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 26.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CenteredSelectableOptionCard(
    primaryText: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    verticalPadding: Int = 18
) {
    val activeGreen = Color(0xFF00FF88)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = !isSelected, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) activeGreen else Color(0xDF0A0F12)
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.2.dp,
            color = if (isSelected) activeGreen else Color(0xFF25323A)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = verticalPadding.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = primaryText,
                color = if (isSelected) Color.Black else Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SportSelectionMenuScreen(
    isLeftHanded: Boolean,
    onBackToHand: () -> Unit,
    onSelectSport: (GripSport) -> Unit
) {
    val handText = if (isLeftHanded) "Left-Handed" else "Right-Handed"
    val coroutineScope = rememberCoroutineScope()
    var pendingSport by remember { mutableStateOf<GripSport?>(null) }

    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.TennisCourt,
        scrimAlpha = 0.65f
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "GripVision AI",
                    color = Color(0xFF00FF88),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "$handText • Select Sport",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(28.dp))

                GripSport.entries.forEach { sport ->
                    CenteredSelectableOptionCard(
                        primaryText = sport.label,
                        isSelected = pendingSport == sport,
                        verticalPadding = 22,
                        modifier = Modifier.padding(vertical = 8.dp),
                        onClick = {
                            if (pendingSport == null) {
                                pendingSport = sport
                                coroutineScope.launch {
                                    delay(SELECT_HIGHLIGHT_MS)
                                    onSelectSport(sport)
                                    pendingSport = null
                                }
                            }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onBackToHand,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xDD172026)),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "← Main Menu",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun StrokeSelectionScreen(
    sport: GripSport,
    isLeftHanded: Boolean,
    backhandStyle: BackhandStyle,
    onSelectBackhandStyle: (BackhandStyle) -> Unit,
    onSelectStroke: (StrokeType) -> Unit,
    onBackToSport: () -> Unit,
    onMainMenu: () -> Unit
) {
    val strokes = remember(sport) { getStrokesFor(sport) }
    val coroutineScope = rememberCoroutineScope()
    var pendingStroke by remember { mutableStateOf<StrokeType?>(null) }

    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.forSport(sport),
        scrimAlpha = 0.66f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(onClick = onBackToSport, shape = CircleShape) {
                        Text("← Sport", color = Color.White, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onMainMenu, shape = CircleShape) {
                        Text("Main Menu", color = Color(0xFF00FF88), fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = sport.label,
                    color = Color(0xFF00FF88),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${if (isLeftHanded) "Left-Handed" else "Right-Handed"} • Select Stroke",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                strokes.forEach { stroke ->
                    val extraLabel = if (stroke == StrokeType.BACKHAND) " (${backhandStyle.label})" else ""
                    CenteredSelectableOptionCard(
                        primaryText = "${stroke.label.uppercase()}$extraLabel",
                        isSelected = pendingStroke == stroke,
                        verticalPadding = 13,
                        modifier = Modifier.padding(vertical = 4.dp),
                        onClick = {
                            if (pendingStroke == null) {
                                pendingStroke = stroke
                                coroutineScope.launch {
                                    delay(SELECT_HIGHLIGHT_MS)
                                    onSelectStroke(stroke)
                                    pendingStroke = null
                                }
                            }
                        }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BackhandStyle.entries.forEach { style ->
                    val selected = backhandStyle == style
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .background(
                                color = if (selected) Color(0xFFFFD740) else Color(0xCC121A1E),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectBackhandStyle(style) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (style == BackhandStyle.ONE_HANDED) "Backhand: 1H" else "Backhand: 2H",
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ShotSelectionScreen(
    sport: GripSport,
    stroke: StrokeType,
    isLeftHanded: Boolean,
    onSelectShot: (String) -> Unit,
    onBackToStroke: () -> Unit,
    onMainMenu: () -> Unit
) {
    val shots = remember(sport, stroke) { getShotsFor(sport, stroke) }
    val coroutineScope = rememberCoroutineScope()
    var pendingShot by remember { mutableStateOf<String?>(null) }

    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.forSport(sport),
        scrimAlpha = 0.66f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OutlinedButton(onClick = onBackToStroke, shape = CircleShape) {
                    Text("← Stroke", color = Color.White, fontSize = 12.sp)
                }
                OutlinedButton(onClick = onMainMenu, shape = CircleShape) {
                    Text("Main Menu", color = Color(0xFF00FF88), fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "${sport.label} • ${stroke.label}",
                color = Color(0xFF00FF88),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "${if (isLeftHanded) "Left-Handed" else "Right-Handed"} • Select Shot",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            shots.forEach { shot ->
                CenteredSelectableOptionCard(
                    primaryText = shot.uppercase(),
                    isSelected = pendingShot == shot,
                    verticalPadding = 14,
                    modifier = Modifier.padding(vertical = 4.dp),
                    onClick = {
                        if (pendingShot == null) {
                            pendingShot = shot
                            coroutineScope.launch {
                                delay(SELECT_HIGHLIGHT_MS)
                                onSelectShot(shot)
                                pendingShot = null
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun GripPreviewScreen(
    sport: GripSport,
    stroke: StrokeType,
    shotName: String,
    target: GripTarget,
    onStartCapture: () -> Unit,
    onBackToShot: () -> Unit,
    onMainMenu: () -> Unit
) {
    val bevelBadgeText = if (target.supportTargetBevel != null) {
        "BEVEL ${target.targetBevel} + ${target.supportTargetBevel}"
    } else {
        "BEVEL ${target.targetBevel}"
    }

    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.forSport(sport),
        scrimAlpha = 0.68f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OutlinedButton(onClick = onBackToShot, shape = CircleShape) {
                    Text("← Shot", color = Color.White, fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(onClick = onMainMenu, shape = CircleShape) {
                    Text("Main Menu", color = Color(0xFF00FF88), fontSize = 12.sp, maxLines = 1)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${sport.label} • ${stroke.label.uppercase()} • ${shotName.uppercase()}",
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = target.gripName,
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .background(
                            color = target.bevelColor,
                            shape = CircleShape
                        )
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bevelBadgeText,
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onStartCapture),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xE60A0F12)),
                    border = BorderStroke(1.2.dp, Color(0xFF00FF88).copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "How to find this grip →",
                        color = Color(0xFF00FF88),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

// ==========================================
// 5. MAIN APP FLOW & PROXIMITY PULSE + FLASH
// ==========================================

@Composable
fun GripVisionApp() {
    var flowStep by remember { mutableStateOf(AppFlowStep.LOAD_UP) }
    var aiMode by remember { mutableStateOf(AiAnalysisMode.ONLINE_GEMINI) }
    var isLeftHanded by remember { mutableStateOf(false) }
    var selectedSport by remember { mutableStateOf(GripSport.PADEL) }
    var selectedStroke by remember { mutableStateOf(StrokeType.SMASH) }
    var selectedShot by remember { mutableStateOf("Bandeja") }
    var backhandStyle by remember { mutableStateOf(BackhandStyle.ONE_HANDED) }

    var captureStage by remember { mutableStateOf(CaptureStage.HANDLE_PICTURE) }
    var handleBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var handInGripBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var finalGripBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var auditResult by remember { mutableStateOf<GripAuditResult?>(null) }

    val currentTarget = getGripTarget(
        sport = selectedSport,
        stroke = selectedStroke,
        shotName = selectedShot,
        backhandStyle = backhandStyle,
        isLeftHanded = isLeftHanded
    )

    fun resetCaptures() {
        captureStage = CaptureStage.HANDLE_PICTURE
        handleBitmap = null
        handInGripBitmap = null
        finalGripBitmap = null
        auditResult = null
    }

    when (flowStep) {
        AppFlowStep.LOAD_UP -> {
            LoadUpScreen(
                onContinue = { flowStep = AppFlowStep.HAND_SELECTION }
            )
        }

        AppFlowStep.HAND_SELECTION -> {
            DominantHandSelectionScreen(
                aiMode = aiMode,
                onSelectAiMode = { aiMode = it },
                onSelectHand = { leftSelected ->
                    isLeftHanded = leftSelected
                    flowStep = AppFlowStep.SPORT_SELECTION
                }
            )
        }

        AppFlowStep.SPORT_SELECTION -> {
            SportSelectionMenuScreen(
                isLeftHanded = isLeftHanded,
                onBackToHand = { flowStep = AppFlowStep.HAND_SELECTION },
                onSelectSport = { sport ->
                    selectedSport = sport
                    flowStep = AppFlowStep.STROKE_SELECTION
                }
            )
        }

        AppFlowStep.STROKE_SELECTION -> {
            StrokeSelectionScreen(
                sport = selectedSport,
                isLeftHanded = isLeftHanded,
                backhandStyle = backhandStyle,
                onSelectBackhandStyle = { backhandStyle = it },
                onSelectStroke = { stroke ->
                    selectedStroke = stroke
                    selectedShot = getShotsFor(selectedSport, stroke).first()
                    flowStep = AppFlowStep.SHOT_SELECTION
                },
                onBackToSport = { flowStep = AppFlowStep.SPORT_SELECTION },
                onMainMenu = {
                    resetCaptures()
                    flowStep = AppFlowStep.HAND_SELECTION
                }
            )
        }

        AppFlowStep.SHOT_SELECTION -> {
            ShotSelectionScreen(
                sport = selectedSport,
                stroke = selectedStroke,
                isLeftHanded = isLeftHanded,
                onSelectShot = { shot ->
                    selectedShot = shot
                    flowStep = AppFlowStep.GRIP_PREVIEW
                },
                onBackToStroke = { flowStep = AppFlowStep.STROKE_SELECTION },
                onMainMenu = {
                    resetCaptures()
                    flowStep = AppFlowStep.HAND_SELECTION
                }
            )
        }

        AppFlowStep.GRIP_PREVIEW -> {
            GripPreviewScreen(
                sport = selectedSport,
                stroke = selectedStroke,
                shotName = selectedShot,
                target = currentTarget,
                onStartCapture = {
                    resetCaptures()
                    flowStep = AppFlowStep.CAMERA_CAPTURE
                },
                onBackToShot = { flowStep = AppFlowStep.SHOT_SELECTION },
                onMainMenu = {
                    resetCaptures()
                    flowStep = AppFlowStep.HAND_SELECTION
                }
            )
        }

        AppFlowStep.CAMERA_CAPTURE -> {
            ThreePictureCaptureScreen(
                sport = selectedSport,
                stroke = selectedStroke,
                shotName = selectedShot,
                target = currentTarget,
                aiMode = aiMode,
                onToggleAiMode = {
                    aiMode = if (aiMode == AiAnalysisMode.ONLINE_GEMINI) {
                        AiAnalysisMode.OFFLINE_MEDIAPIPE
                    } else {
                        AiAnalysisMode.ONLINE_GEMINI
                    }
                },
                isLeftHanded = isLeftHanded,
                isTwoHandedBackhand = selectedStroke == StrokeType.BACKHAND && backhandStyle == BackhandStyle.TWO_HANDED,
                captureStage = captureStage,
                handleBitmap = handleBitmap,
                handInGripBitmap = handInGripBitmap,
                finalGripBitmap = finalGripBitmap,
                onCaptureStageChange = { captureStage = it },
                onHandleCaptured = { handleBitmap = it },
                onHandInGripCaptured = { handInGripBitmap = it },
                onFinalGripCaptured = { finalGripBitmap = it },
                onRunAiCheck = { result ->
                    auditResult = result
                    flowStep = AppFlowStep.AI_GRIP_RESULT
                },
                onBackToPreview = { flowStep = AppFlowStep.GRIP_PREVIEW },
                onMainMenu = {
                    resetCaptures()
                    flowStep = AppFlowStep.HAND_SELECTION
                }
            )
        }

        AppFlowStep.AI_GRIP_RESULT -> {
            val result = auditResult ?: return
            AiGripResultScreen(
                sport = selectedSport,
                stroke = selectedStroke,
                shotName = selectedShot,
                target = currentTarget,
                isLeftHanded = isLeftHanded,
                finalGripBitmap = finalGripBitmap ?: handInGripBitmap,
                result = result,
                onRetake = {
                    finalGripBitmap = null
                    auditResult = null
                    captureStage = CaptureStage.FINAL_GRIP_PICTURE
                    flowStep = AppFlowStep.CAMERA_CAPTURE
                },
                onNewShot = {
                    resetCaptures()
                    flowStep = AppFlowStep.SHOT_SELECTION
                },
                onMainMenu = {
                    resetCaptures()
                    flowStep = AppFlowStep.HAND_SELECTION
                }
            )
        }
    }
}

@Composable
private fun ThreePictureCaptureScreen(
    sport: GripSport,
    stroke: StrokeType,
    shotName: String,
    target: GripTarget,
    aiMode: AiAnalysisMode,
    onToggleAiMode: () -> Unit,
    isLeftHanded: Boolean,
    isTwoHandedBackhand: Boolean,
    captureStage: CaptureStage,
    handleBitmap: Bitmap?,
    handInGripBitmap: Bitmap?,
    finalGripBitmap: Bitmap?,
    onCaptureStageChange: (CaptureStage) -> Unit,
    onHandleCaptured: (Bitmap?) -> Unit,
    onHandInGripCaptured: (Bitmap?) -> Unit,
    onFinalGripCaptured: (Bitmap?) -> Unit,
    onRunAiCheck: (GripAuditResult) -> Unit,
    onBackToPreview: () -> Unit,
    onMainMenu: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    var isCheckingWithAi by remember { mutableStateOf(false) }
    var handState by remember { mutableStateOf(HandTrackingState()) }

    var holdStartMs by remember { mutableLongStateOf(0L) }
    var holdProgress by remember { mutableStateOf(0f) }
    var autoTriggeredForStage2 by remember { mutableStateOf(false) }
    var screenFlashAlpha by remember { mutableStateOf(0f) }
    var lastHapticPulseMs by remember { mutableLongStateOf(0L) }

    val animatedFlashAlpha by animateFloatAsState(
        targetValue = screenFlashAlpha,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "captureFlashAlpha"
    )

    LaunchedEffect(screenFlashAlpha) {
        if (screenFlashAlpha > 0f) {
            delay(140L)
            screenFlashAlpha = 0f
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val tracker = remember {
        GripHandTracker(context) { newState ->
            handState = newState
        }
    }

    val activePreviewBitmap = when (captureStage) {
        CaptureStage.HANDLE_PICTURE -> handleBitmap
        CaptureStage.HAND_SPOT_CHECK -> null
        CaptureStage.HAND_ON_HANDLE_PICTURE -> handInGripBitmap
        CaptureStage.FINAL_GRIP_PICTURE -> finalGripBitmap
    }

    val liveTrackingEnabled = captureStage == CaptureStage.HAND_SPOT_CHECK ||
        captureStage == CaptureStage.HAND_ON_HANDLE_PICTURE

    LaunchedEffect(captureStage, isTwoHandedBackhand) {
        tracker.resetSmoothing()
        tracker.maxHandsToTrack = if (isTwoHandedBackhand) 2 else 1
        tracker.runLiveHandDetection = liveTrackingEnabled
        holdStartMs = 0L
        holdProgress = 0f
        if (captureStage == CaptureStage.HAND_ON_HANDLE_PICTURE) {
            autoTriggeredForStage2 = false
        }
        tracker.onFrameCaptured = { bitmap ->
            when (captureStage) {
                CaptureStage.HANDLE_PICTURE -> {
                    onHandleCaptured(bitmap)
                    screenFlashAlpha = 0.85f
                    onCaptureStageChange(CaptureStage.HAND_SPOT_CHECK)
                }
                CaptureStage.HAND_SPOT_CHECK -> {
                    onHandInGripCaptured(bitmap)
                }
                CaptureStage.HAND_ON_HANDLE_PICTURE -> {
                    onHandInGripCaptured(bitmap)
                    if (autoTriggeredForStage2) {
                        screenFlashAlpha = 0.85f
                        onCaptureStageChange(CaptureStage.FINAL_GRIP_PICTURE)
                    }
                }
                CaptureStage.FINAL_GRIP_PICTURE -> onFinalGripCaptured(bitmap)
            }
        }
    }

    val pair: HandPair = remember(handState.hands, isLeftHanded) {
        resolveHandPair(handState.hands, isLeftHanded)
    }
    val anchorPoint: SmoothedPoint? = pair.anchorHand?.landmarks?.getOrNull(5)
    val supportPoint: SmoothedPoint? = pair.supportHand?.landmarks?.getOrNull(5)

    val anchorBevel: Int? = anchorPoint?.let { pt: SmoothedPoint ->
        estimateBevelFromNormalizedPoint(pt, isLeftHanded)
    }
    val supportBevel: Int? = supportPoint?.let { pt: SmoothedPoint ->
        estimateBevelFromNormalizedPoint(pt, isLeftHanded)
    }

    val centerProximity: Float = remember(handState.isHandVisible, anchorPoint) {
        if (!handState.isHandVisible || anchorPoint == null) {
            0f
        } else {
            val dist = hypot(
                (anchorPoint.x - OVERLAY_CENTER_X).toDouble(),
                (anchorPoint.y - OVERLAY_CENTER_Y).toDouble()
            ).toFloat()
            (1f - (dist / 0.34f)).coerceIn(0f, 1f)
        }
    }

    val knuckleNearCenterSpot: Boolean = centerProximity >= 0.72f

    LaunchedEffect(captureStage, handState.isHandVisible, centerProximity, knuckleNearCenterSpot) {
        if (captureStage == CaptureStage.HAND_SPOT_CHECK && handState.isHandVisible && centerProximity > 0.25f) {
            val now = SystemClock.uptimeMillis()
            val pulseIntervalMs = (520L - (centerProximity * 320L).toLong()).coerceIn(180L, 520L)
            if (now - lastHapticPulseMs >= pulseIntervalMs) {
                lastHapticPulseMs = now
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                triggerVibrationPulse(
                    context = context,
                    durationMs = if (knuckleNearCenterSpot) 50L else 24L,
                    amplitude = (90 + centerProximity * 140).roundToInt().coerceIn(80, 240)
                )
            }
        }
    }

    LaunchedEffect(captureStage, knuckleNearCenterSpot) {
        if (captureStage != CaptureStage.HAND_SPOT_CHECK) {
            return@LaunchedEffect
        }
        if (!knuckleNearCenterSpot) {
            holdStartMs = 0L
            holdProgress = 0f
            return@LaunchedEffect
        }
        if (holdStartMs == 0L) {
            holdStartMs = SystemClock.uptimeMillis()
        }
        while (captureStage == CaptureStage.HAND_SPOT_CHECK && knuckleNearCenterSpot) {
            val elapsed = SystemClock.uptimeMillis() - holdStartMs
            holdProgress = (elapsed.toFloat() / KNUCKLE_LOCK_MS.toFloat()).coerceIn(0f, 1f)
            if (elapsed >= KNUCKLE_LOCK_MS) {
                holdStartMs = 0L
                holdProgress = 1f
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                triggerVibrationPulse(context = context, durationMs = 95L, amplitude = 230)
                onCaptureStageChange(CaptureStage.HAND_ON_HANDLE_PICTURE)
                break
            }
            delay(35L)
        }
    }

    val closenessToTarget: Float by remember(
        captureStage,
        handState.isHandVisible,
        anchorBevel,
        supportBevel,
        target.targetBevel,
        target.supportTargetBevel,
        isTwoHandedBackhand
    ) {
        mutableStateOf(
            if (captureStage != CaptureStage.HAND_ON_HANDLE_PICTURE ||
                !handState.isHandVisible ||
                anchorBevel == null
            ) {
                0f
            } else {
                val anchorDist = circularBevelDistance(anchorBevel, target.targetBevel)
                val baseCloseness = when (anchorDist) {
                    0 -> 1.0f
                    1 -> 0.72f
                    2 -> 0.42f
                    else -> 0.15f
                }
                if (isTwoHandedBackhand) {
                    val expectedSupport = target.supportTargetBevel ?: 7
                    val supportDist = supportBevel?.let { b: Int ->
                        minOf(
                            circularBevelDistance(b, expectedSupport),
                            circularBevelDistance(b, 6)
                        )
                    } ?: 4
                    val supportCloseness = when (supportDist) {
                        0 -> 1.0f
                        1 -> 0.70f
                        2 -> 0.40f
                        else -> 0.15f
                    }
                    minOf(baseCloseness, supportCloseness)
                } else {
                    baseCloseness
                }
            }
        )
    }

    LaunchedEffect(captureStage, anchorBevel, supportBevel, autoTriggeredForStage2) {
        if (captureStage != CaptureStage.HAND_ON_HANDLE_PICTURE || autoTriggeredForStage2) {
            holdStartMs = 0L
            holdProgress = 0f
            return@LaunchedEffect
        }

        val anchorMatched = anchorBevel == target.targetBevel
        val supportMatched = if (isTwoHandedBackhand) {
            val expectedSupport = target.supportTargetBevel ?: 7
            supportBevel == expectedSupport || supportBevel == 6
        } else {
            true
        }

        if (!anchorMatched || !supportMatched) {
            holdStartMs = 0L
            holdProgress = 0f
            return@LaunchedEffect
        }

        if (holdStartMs == 0L) {
            holdStartMs = SystemClock.uptimeMillis()
        }

        while (!autoTriggeredForStage2 && captureStage == CaptureStage.HAND_ON_HANDLE_PICTURE) {
            val elapsed = SystemClock.uptimeMillis() - holdStartMs
            holdProgress = (elapsed.toFloat() / KNUCKLE_LOCK_MS.toFloat()).coerceIn(0f, 1f)
            if (elapsed >= KNUCKLE_LOCK_MS) {
                autoTriggeredForStage2 = true
                holdStartMs = 0L
                holdProgress = 1f
                triggerVibrationPulse(context = context, durationMs = 80L, amplitude = 210)
                screenFlashAlpha = 0.85f
                tracker.captureNextFrame = true
                break
            }
            delay(35L)
        }
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            tracker.captureNextFrame = false
            tracker.runLiveHandDetection = false
            tracker.onFrameCaptured = null
            cameraExecutor.shutdown()
            tracker.close()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasCameraPermission) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener(
                        {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }

                            val imageAnalysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also {
                                    it.setAnalyzer(cameraExecutor) { proxy ->
                                        tracker.processFrame(proxy)
                                    }
                                }

                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageAnalysis
                            )
                        },
                        ContextCompat.getMainExecutor(ctx)
                    )
                    previewView
                }
            )
        }

        if (activePreviewBitmap != null) {
            Image(
                bitmap = activePreviewBitmap.asImageBitmap(),
                contentDescription = "Captured Picture",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        when (captureStage) {
            CaptureStage.HANDLE_PICTURE -> {
                ButtCapHandleOverlay(
                    targetBevel = target.targetBevel,
                    supportTargetBevel = target.supportTargetBevel,
                    targetColor = target.bevelColor,
                    isLeftHanded = isLeftHanded,
                    showSilhouette = handleBitmap == null,
                    proximityCloseness = 0f
                )
            }
            CaptureStage.HAND_SPOT_CHECK -> {
                CenterHandKnuckleGuideOverlay(
                    spotColor = target.bevelColor,
                    isLeftHanded = isLeftHanded,
                    knuckleLocked = knuckleNearCenterSpot,
                    proximityCloseness = centerProximity,
                    holdProgress = holdProgress,
                    trackedKnucklePoint = anchorPoint
                )
            }
            CaptureStage.HAND_ON_HANDLE_PICTURE -> {
                ButtCapHandleOverlay(
                    targetBevel = target.targetBevel,
                    supportTargetBevel = target.supportTargetBevel,
                    targetColor = target.bevelColor,
                    isLeftHanded = isLeftHanded,
                    showSilhouette = false,
                    proximityCloseness = closenessToTarget
                )
            }
            CaptureStage.FINAL_GRIP_PICTURE -> {
                ButtCapHandleOverlay(
                    targetBevel = target.targetBevel,
                    supportTargetBevel = target.supportTargetBevel,
                    targetColor = target.bevelColor,
                    isLeftHanded = isLeftHanded,
                    showSilhouette = false,
                    proximityCloseness = 0f
                )
            }
        }

        if (liveTrackingEnabled && handState.isHandVisible && activePreviewBitmap == null) {
            BaseKnuckleSpotOverlay(
                hands = handState.hands,
                isLeftHanded = isLeftHanded,
                isTwoHandedBackhand = isTwoHandedBackhand,
                singleHandColor = target.bevelColor,
                proximityCloseness = if (captureStage == CaptureStage.HAND_SPOT_CHECK) centerProximity else closenessToTarget
            )
        }

        if (animatedFlashAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = animatedFlashAlpha.coerceIn(0f, 0.9f)))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = false,
                    onClick = onMainMenu,
                    label = { Text("Main", fontSize = 11.sp, maxLines = 1) }
                )
                FilterChip(
                    selected = false,
                    onClick = onBackToPreview,
                    label = { Text("← Grip", fontSize = 11.sp, maxLines = 1) }
                )
            }

            Box(
                modifier = Modifier
                    .background(
                        color = if (aiMode == AiAnalysisMode.ONLINE_GEMINI) Color(0xFF00E5FF) else Color(0xCC121A1E),
                        shape = CircleShape
                    )
                    .clickable { onToggleAiMode() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = aiMode.badge,
                    color = if (aiMode == AiAnalysisMode.ONLINE_GEMINI) Color.Black else Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }

        if (captureStage == CaptureStage.HAND_SPOT_CHECK || captureStage == CaptureStage.HAND_ON_HANDLE_PICTURE) {
            val dominantLabel = if (isLeftHanded) "Left Hand" else "Right Hand"
            val statusText = if (captureStage == CaptureStage.HAND_SPOT_CHECK) {
                if (handState.isHandVisible) {
                    val pct = (centerProximity * 100f).roundToInt()
                    "$dominantLabel • ${pct}% Docked"
                } else {
                    "$dominantLabel Base Knuckle Guide"
                }
            } else {
                val b1 = anchorBevel?.toString() ?: "--"
                if (isTwoHandedBackhand) {
                    val b2 = supportBevel?.toString() ?: "--"
                    "Bevel $b1 (Tgt ${target.targetBevel}) • Top B$b2"
                } else {
                    "Knuckle: Bevel $b1 (Target ${target.targetBevel})"
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 50.dp, start = 16.dp, end = 16.dp)
                    .background(Color(0xDD10181C), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = statusText,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CaptureStage.entries.forEach { stage ->
                    val done = stage.stepNumber < captureStage.stepNumber
                    val active = stage == captureStage
                    Box(
                        modifier = Modifier
                            .size(if (active) 11.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    done -> Color(0xFF00FF88)
                                    active -> Color(0xFF00E5FF)
                                    else -> Color(0xFF3A4850)
                                }
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xE6121A1E))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = captureStage.title,
                        color = Color(0xFF00E5FF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = captureStage.prompt,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    if ((captureStage == CaptureStage.HAND_SPOT_CHECK ||
                            captureStage == CaptureStage.HAND_ON_HANDLE_PICTURE) &&
                        holdProgress > 0f
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { holdProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                            color = Color(0xFF00FF88),
                            trackColor = Color(0xFF28333A)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (captureStage) {
                CaptureStage.HANDLE_PICTURE -> {
                    Button(
                        onClick = { tracker.captureNextFrame = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00FF88),
                            contentColor = Color.Black
                        ),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = "SNAP HANDLE →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                CaptureStage.HAND_SPOT_CHECK -> {
                    Button(
                        onClick = { onCaptureStageChange(CaptureStage.HAND_ON_HANDLE_PICTURE) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00FF88),
                            contentColor = Color.Black
                        ),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = "CONTINUE TO BEVEL →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                CaptureStage.HAND_ON_HANDLE_PICTURE -> {
                    Button(
                        onClick = {
                            autoTriggeredForStage2 = true
                            screenFlashAlpha = 0.85f
                            tracker.captureNextFrame = true
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = "SNAP & NEXT →",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                CaptureStage.FINAL_GRIP_PICTURE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (finalGripBitmap == null) {
                                    tracker.captureNextFrame = true
                                } else {
                                    onFinalGripCaptured(null)
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = if (finalGripBitmap == null) "SNAP GRIP PIC" else "RETAKE PIC",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (finalGripBitmap != null) {
                            Button(
                                enabled = !isCheckingWithAi,
                                onClick = {
                                    isCheckingWithAi = true
                                    coroutineScope.launch {
                                        val picsToCheck = listOfNotNull(handInGripBitmap, finalGripBitmap)
                                        val aiResult = if (aiMode == AiAnalysisMode.ONLINE_GEMINI) {
                                            val onlineAttempt = OnlineGeminiGripAnalyzer.analyze(
                                                handleBitmap = handleBitmap,
                                                handInGripBitmap = handInGripBitmap,
                                                finalGripBitmap = finalGripBitmap,
                                                sport = sport,
                                                stroke = stroke,
                                                shotName = shotName,
                                                target = target,
                                                isLeftHanded = isLeftHanded,
                                                isTwoHandedBackhand = isTwoHandedBackhand
                                            )
                                            onlineAttempt.getOrElse {
                                                withContext(Dispatchers.Default) {
                                                    tracker.analyzeGripBitmapsOffline(
                                                        bitmaps = picsToCheck,
                                                        target = target,
                                                        isLeftHanded = isLeftHanded,
                                                        isTwoHandedBackhand = isTwoHandedBackhand,
                                                        shotName = shotName,
                                                        fallbackNotice = "Offline Fallback (No Online Connection)"
                                                    )
                                                }
                                            }
                                        } else {
                                            withContext(Dispatchers.Default) {
                                                tracker.analyzeGripBitmapsOffline(
                                                    bitmaps = picsToCheck,
                                                    target = target,
                                                    isLeftHanded = isLeftHanded,
                                                    isTwoHandedBackhand = isTwoHandedBackhand,
                                                    shotName = shotName
                                                )
                                            }
                                        }
                                        isCheckingWithAi = false
                                        onRunAiCheck(aiResult)
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF00FF88),
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                if (isCheckingWithAi) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.Black
                                    )
                                } else {
                                    Text(
                                        text = "AI CHECK GRIP →",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CenterHandKnuckleGuideOverlay(
    spotColor: Color,
    isLeftHanded: Boolean,
    knuckleLocked: Boolean,
    proximityCloseness: Float = 0f,
    holdProgress: Float = 0f,
    trackedKnucklePoint: SmoothedPoint? = null
) {
    val clampedProximity = proximityCloseness.coerceIn(0f, 1f)
    val pulseDurationMs = (760 - (clampedProximity * 440)).roundToInt().coerceIn(280, 760)

    val flashTransition = rememberInfiniteTransition(label = "baseKnuckleDockPulse")
    val pulseWave by flashTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = pulseDurationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dockPulseWave"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val cx = w * OVERLAY_CENTER_X
        val cy = h * OVERLAY_CENTER_Y

        val dir = if (isLeftHanded) -1f else 1f
        val palmHalfW = 36.dp.toPx()
        val handOutline = Path().apply {
            moveTo(cx - palmHalfW * 0.78f, cy + 92.dp.toPx())
            cubicTo(
                cx - palmHalfW * 0.95f, cy + 56.dp.toPx(),
                cx - palmHalfW, cy + 20.dp.toPx(),
                cx - palmHalfW * 0.92f, cy - 12.dp.toPx()
            )
            if (!isLeftHanded) {
                lineTo(cx - palmHalfW * 1.32f, cy + 16.dp.toPx())
                cubicTo(
                    cx - palmHalfW * 1.52f, cy + 12.dp.toPx(),
                    cx - palmHalfW * 1.48f, cy - 12.dp.toPx(),
                    cx - palmHalfW * 0.85f, cy - 28.dp.toPx()
                )
            } else {
                lineTo(cx - palmHalfW * 0.85f, cy - 34.dp.toPx())
            }

            val fingerTopY = cy - 72.dp.toPx()
            val fingerSpan = palmHalfW * 1.85f
            val startX = cx - palmHalfW * 0.90f
            val stepX = fingerSpan / 4f

            for (i in 0 until 4) {
                val fBaseX = startX + i * stepX
                val peakLift = when (i) {
                    1 -> 8.dp.toPx()
                    0, 2 -> 2.dp.toPx()
                    else -> -12.dp.toPx()
                }
                val fPeakY = fingerTopY - peakLift
                val fTipX = fBaseX + (stepX * 0.5f) + (dir * 3.dp.toPx())

                quadraticBezierTo(
                    fBaseX + (stepX * 0.15f), fPeakY,
                    fTipX, fPeakY
                )
                quadraticBezierTo(
                    fBaseX + (stepX * 0.85f), fPeakY,
                    fBaseX + stepX, cy - 24.dp.toPx()
                )
            }

            if (isLeftHanded) {
                cubicTo(
                    cx + palmHalfW * 1.45f, cy - 12.dp.toPx(),
                    cx + palmHalfW * 1.52f, cy + 12.dp.toPx(),
                    cx + palmHalfW * 1.32f, cy + 18.dp.toPx()
                )
                lineTo(cx + palmHalfW * 0.92f, cy - 6.dp.toPx())
            }

            cubicTo(
                cx + palmHalfW, cy + 20.dp.toPx(),
                cx + palmHalfW * 0.95f, cy + 56.dp.toPx(),
                cx + palmHalfW * 0.78f, cy + 92.dp.toPx()
            )
            close()
        }

        drawPath(
            path = handOutline,
            color = Color.White.copy(alpha = 0.42f),
            style = Stroke(
                width = 2.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            )
        )

        val activeColor = if (knuckleLocked) Color(0xFF00FF88) else spotColor
        val centerOffset = Offset(cx, cy)

        if (trackedKnucklePoint != null) {
            val liveOffset = Offset(trackedKnucklePoint.x * w, trackedKnucklePoint.y * h)
            drawLine(
                color = activeColor.copy(alpha = (0.28f + clampedProximity * 0.52f).coerceAtMost(0.85f)),
                start = liveOffset,
                end = centerOffset,
                strokeWidth = (2f + clampedProximity * 3f).dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

        val growthScale = 1f + (clampedProximity * 0.55f) + (pulseWave * (0.14f + clampedProximity * 0.35f))
        val auraRadius = 30.dp.toPx() * growthScale
        val ringRadius = 18.dp.toPx() * (1f + clampedProximity * 0.35f + pulseWave * 0.12f)

        drawCircle(
            color = activeColor.copy(alpha = (0.18f + clampedProximity * 0.30f + pulseWave * 0.12f).coerceAtMost(0.65f)),
            radius = auraRadius,
            center = centerOffset
        )

        drawCircle(
            color = activeColor.copy(alpha = 0.9f),
            radius = ringRadius,
            center = centerOffset,
            style = Stroke(width = (2.4f + clampedProximity * 1.4f).dp.toPx())
        )

        if (holdProgress > 0f) {
            val arcRadius = ringRadius + 7.dp.toPx()
            drawArc(
                color = Color(0xFF00FF88),
                startAngle = -90f,
                sweepAngle = holdProgress.coerceIn(0f, 1f) * 360f,
                useCenter = false,
                topLeft = Offset(cx - arcRadius, cy - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        val armLen = 6.dp.toPx() * (1f + clampedProximity * 0.25f)
        drawLine(
            color = Color.White,
            start = Offset(cx - armLen, cy),
            end = Offset(cx + armLen, cy),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(cx, cy - armLen),
            end = Offset(cx, cy + armLen),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun AiGripResultScreen(
    sport: GripSport,
    stroke: StrokeType,
    shotName: String,
    target: GripTarget,
    isLeftHanded: Boolean,
    finalGripBitmap: Bitmap?,
    result: GripAuditResult,
    onRetake: () -> Unit,
    onNewShot: () -> Unit,
    onMainMenu: () -> Unit
) {
    FuturisticCourtBackdrop(
        imageRes = AppBackgrounds.forSport(sport),
        scrimAlpha = 0.72f
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${sport.label} • ${stroke.label} • $shotName",
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onMainMenu, shape = CircleShape) {
                    Text("Main Menu", color = Color(0xFF00FF88), fontSize = 12.sp)
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (finalGripBitmap != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        Image(
                            bitmap = finalGripBitmap.asImageBitmap(),
                            contentDescription = "Final Grip Photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        ButtCapHandleOverlay(
                            targetBevel = target.targetBevel,
                            supportTargetBevel = target.supportTargetBevel,
                            targetColor = target.bevelColor,
                            isLeftHanded = isLeftHanded,
                            showSilhouette = false
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                GripMatchGauge(
                    score = result.score,
                    ringColor = when {
                        result.score >= 90 -> Color(0xFF00FF88)
                        result.score >= 70 -> Color(0xFFFFD740)
                        else -> Color(0xFFFF5252)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = result.sourceEngine,
                    color = Color(0xFF00E5FF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = result.headline,
                    color = when {
                        result.score >= 90 -> Color(0xFF00FF88)
                        result.score >= 70 -> Color(0xFFFFD740)
                        else -> Color(0xFFFF5252)
                    },
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Detected: ${result.detectedGripLabel}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xE60A0F12)),
                    border = BorderStroke(1.2.dp, Color(0xFF25323A))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = result.detail,
                            color = Color.White,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = target.fullGripInfo,
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRetake,
                    modifier = Modifier.weight(1f),
                    shape = CircleShape
                ) {
                    Text("Retake AI Pic", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onNewShot,
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00FF88),
                        contentColor = Color.Black
                    )
                ) {
                    Text("Another Shot", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ==========================================
// 6. BUTT-CAP HANDLE SILHOUETTE & KNUCKLE SPOTS
// ==========================================

@Composable
fun ButtCapHandleOverlay(
    targetBevel: Int,
    supportTargetBevel: Int? = null,
    targetColor: Color,
    isLeftHanded: Boolean,
    showSilhouette: Boolean,
    proximityCloseness: Float = 0f
) {
    val clampedProximity = proximityCloseness.coerceIn(0f, 1f)
    val pulseDurationMs = (950 - (clampedProximity * 600)).roundToInt().coerceIn(320, 950)

    val pulseTransition = rememberInfiniteTransition(label = "bevelProximityPulse")
    val pulseWave by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = pulseDurationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseWave"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        val centerX = w * OVERLAY_CENTER_X
        val centerY = h * OVERLAY_CENTER_Y

        val halfW = w * OVERLAY_HALF_W
        val halfH = h * OVERLAY_HALF_H
        val bevelCutX = halfW * 0.26f
        val bevelCutY = halfH * 0.34f

        if (showSilhouette) {
            val capPath = Path().apply {
                moveTo(centerX - halfW + bevelCutX, centerY - halfH)
                lineTo(centerX + halfW - bevelCutX, centerY - halfH)
                lineTo(centerX + halfW, centerY - halfH + bevelCutY)
                lineTo(centerX + halfW, centerY + halfH - bevelCutY)
                lineTo(centerX + halfW - bevelCutX, centerY + halfH)
                lineTo(centerX - halfW + bevelCutX, centerY + halfH)
                lineTo(centerX - halfW, centerY + halfH - bevelCutY)
                lineTo(centerX - halfW, centerY - halfH + bevelCutY)
                close()
            }

            drawPath(
                path = capPath,
                color = Color.White.copy(alpha = 0.32f),
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)
                )
            )
        }

        val textPaint = android.graphics.Paint().apply {
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = 11.sp.toPx()
            isFakeBoldText = true
            isAntiAlias = true
        }

        val proximityGrowthScale = 1f + (clampedProximity * 0.55f) + (pulseWave * (0.14f + clampedProximity * 0.35f))

        for (bevel in 1..8) {
            val pos = buttCapBevelPosition(
                bevel = bevel,
                isLeftHanded = isLeftHanded,
                centerX = centerX,
                centerY = centerY,
                halfW = halfW,
                halfH = halfH
            )

            val isPrimaryTarget = (bevel == targetBevel)
            val isSupportTarget = (supportTargetBevel != null && bevel == supportTargetBevel)
            val isAnyTarget = isPrimaryTarget || isSupportTarget
            val color = when {
                isPrimaryTarget -> targetColor
                isSupportTarget -> SUPPORT_HAND_COLOR
                else -> BEVEL_COLORS.getValue(bevel)
            }

            val baseRadiusDp = when {
                isPrimaryTarget -> 12f * proximityGrowthScale
                isSupportTarget -> 11f * (1f + clampedProximity * 0.3f + pulseWave * 0.12f)
                else -> 9f
            }

            if (isAnyTarget) {
                val outerHaloRadiusDp = (18f + clampedProximity * 14f) * (0.85f + pulseWave * 0.35f)
                drawCircle(
                    color = color.copy(alpha = (0.24f + clampedProximity * 0.25f).coerceAtMost(0.55f)),
                    radius = outerHaloRadiusDp.dp.toPx(),
                    center = pos
                )
            }

            drawCircle(
                color = if (isAnyTarget) color else Color(0xCC10181C),
                radius = baseRadiusDp.dp.toPx(),
                center = pos
            )
            drawCircle(
                color = color,
                radius = baseRadiusDp.dp.toPx(),
                center = pos,
                style = Stroke(width = if (isAnyTarget) 2.2.dp.toPx() else 1.5.dp.toPx())
            )

            textPaint.color = if (isAnyTarget) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            textPaint.textSize = (if (isPrimaryTarget) 11f * (1f + clampedProximity * 0.25f) else 11f).sp.toPx()
            drawContext.canvas.nativeCanvas.drawText(
                bevel.toString(),
                pos.x,
                pos.y + 4.dp.toPx(),
                textPaint
            )
        }
    }
}

@Composable
fun BaseKnuckleSpotOverlay(
    hands: List<TrackedHand>,
    isLeftHanded: Boolean,
    isTwoHandedBackhand: Boolean,
    singleHandColor: Color,
    proximityCloseness: Float = 0f
) {
    if (hands.isEmpty()) return

    val clampedProximity = proximityCloseness.coerceIn(0f, 1f)
    val pulseDurationMs = (620 - (clampedProximity * 340)).roundToInt().coerceIn(260, 620)

    val pulseTransition = rememberInfiniteTransition(label = "liveKnuckleProximityPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.90f,
        targetValue = 1.25f + (clampedProximity * 0.45f),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = pulseDurationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liveKnuckleScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = pulseDurationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liveKnuckleAlpha"
    )

    val pair: HandPair = resolveHandPair(hands, isLeftHanded)

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        hands.forEach { hand: TrackedHand ->
            if (hand.landmarks.size < 21) return@forEach
            val lm5: SmoothedPoint = hand.landmarks[5]
            val knucklePoint = Offset(lm5.x * w, lm5.y * h)

            val isAnchor = (hand === pair.anchorHand)
            val spotColor = when {
                !isTwoHandedBackhand -> singleHandColor
                isAnchor -> DOMINANT_HAND_COLOR
                else -> SUPPORT_HAND_COLOR
            }

            val scale = if (isAnchor) pulseScale * (1f + clampedProximity * 0.35f) else 1f
            val alpha = if (isAnchor) pulseAlpha else 0.9f

            drawCircle(
                color = spotColor.copy(alpha = (0.24f + clampedProximity * 0.25f).coerceAtMost(0.55f)),
                radius = 28.dp.toPx() * scale,
                center = knucklePoint
            )

            drawCircle(
                color = spotColor.copy(alpha = alpha),
                radius = 18.dp.toPx() * (1f + clampedProximity * 0.2f),
                center = knucklePoint,
                style = Stroke(width = 2.4.dp.toPx())
            )

            drawCircle(
                color = Color(0xCC10181C),
                radius = 8.dp.toPx(),
                center = knucklePoint
            )
            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = 8.dp.toPx(),
                center = knucklePoint,
                style = Stroke(width = 2.dp.toPx())
            )
            drawLine(
                color = spotColor,
                start = Offset(knucklePoint.x - 4.dp.toPx(), knucklePoint.y),
                end = Offset(knucklePoint.x + 4.dp.toPx(), knucklePoint.y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = spotColor,
                start = Offset(knucklePoint.x, knucklePoint.y - 4.dp.toPx()),
                end = Offset(knucklePoint.x, knucklePoint.y + 4.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun GripMatchGauge(
    score: Int,
    ringColor: Color
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (score.coerceIn(0, 100) / 100f) * 360f,
        label = "matchSweep"
    )

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(62.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawArc(
                color = ringColor.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx())
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = animatedSweep,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$score%",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}
