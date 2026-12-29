package com.brgvlabs.driftsound.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brgvlabs.driftsound.R
import com.brgvlabs.driftsound.ui.theme.ImmersiveGoldTertiary
import com.brgvlabs.driftsound.ui.theme.ImmersiveLavenderPrimary
import com.brgvlabs.driftsound.ui.theme.ImmersiveTealSecondary
import com.brgvlabs.driftsound.ui.theme.OnImmersiveText
import com.brgvlabs.driftsound.ui.theme.OutfitFontFamily
import com.brgvlabs.driftsound.ui.theme.PlusJakartaFontFamily
import kotlin.math.PI
import kotlin.math.sin

internal object SplashTimings {
    // Combined sequence finishes in 2.4s total (~1.26s BRGV labs + ~1.36s DriftSound with 0.22s overlap).
    const val TOTAL_SPLASH_MS = 2400f
    const val STUDIO_FADE_OUT_START_MS = 1040f
    const val STUDIO_FADE_OUT_END_MS = 1260f
    const val APP_FADE_IN_START_MS = 1040f
    const val APP_FADE_IN_END_MS = 1260f
    const val APP_EXIT_START_MS = 2180f
    const val APP_EXIT_END_MS = 2400f
}

internal fun effectiveSplashFontScaleFactor(systemFontScale: Float): Float {
    val safe = systemFontScale.coerceAtLeast(1f)
    return safe.coerceAtMost(1.35f) / safe
}

internal fun shouldShowSplashForLaunch(fromNotification: Boolean, isStateRestored: Boolean): Boolean {
    return !fromNotification && !isStateRestored
}

private val EaseDraw = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val EaseReveal = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val EasePop = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

// Studio splash palette matching the BRGV labs animation.
private val BrgvBackground = Color(0xFF070512)
private val BrgvGlow = Color(0x57883EFF)
private val BrgvOuterStart = Color(0xFF9E6CFF)
private val BrgvOuterMid = Color(0xFFC365FF)
private val BrgvOuterEnd = Color(0xFFEF5EFF)
private val BrgvInnerStroke = Color(0xFFE400FF)
private val BrgvInnerGlow = Color(0x99E600FF)
private val BrgvInnerFill = Color(0xFF782AFF)
private val BrgvDot = Color(0xFFCFD3DA)
private val BrgvTextTop = Color(0xFFF5F6F8)
private val BrgvTextBottom = Color(0xFFDCDFE6)
private val BrgvLabsSub = Color(0xFFAEB4C0)
private val BrgvTagline = Color(0xFF7F57F5)

// Companion DriftSound splash palette aligned with OLED dark theme.
internal val DriftSplashBackground = Color(0xFF04040A)
private val DriftMoonTop = Color(0xFFF7EFE2)
private val DriftMoonBottom = OnImmersiveText
private val DriftHaloWarm = Color(0xFFF3D5A5)

private val NotoSansFontFamily = FontFamily(
    Font(R.font.noto_sans_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_bold, FontWeight.Bold),
    Font(R.font.noto_sans_extrabold, FontWeight.ExtraBold)
)

private data class SplashStar(val xFrac: Float, val yFrac: Float, val radiusPx: Float, val phase: Float)

private val SPLASH_STARS = listOf(
    SplashStar(0.14f, 0.18f, 2.2f, 0.0f),
    SplashStar(0.84f, 0.15f, 2.0f, 1.2f),
    SplashStar(0.24f, 0.31f, 1.5f, 2.3f),
    SplashStar(0.76f, 0.27f, 1.8f, 0.7f),
    SplashStar(0.11f, 0.62f, 1.6f, 3.1f),
    SplashStar(0.89f, 0.58f, 2.1f, 1.9f),
    SplashStar(0.32f, 0.76f, 1.4f, 2.8f),
    SplashStar(0.72f, 0.79f, 1.7f, 0.4f),
    SplashStar(0.52f, 0.12f, 1.5f, 2.1f),
    SplashStar(0.42f, 0.87f, 1.6f, 1.4f),
    SplashStar(0.65f, 0.19f, 1.3f, 3.6f),
    SplashStar(0.19f, 0.82f, 1.9f, 0.9f)
)

/**
 * Sequential dual splash screen overlay:
 * 1) BRGV labs studio splash (~1.26s)
 * 2) DriftSound OLED app splash (~1.36s)
 * Overlapping crossfade brings total sequence to 2.4s, with tap-to-skip and TalkBack support.
 */
@Composable
fun SplashSequenceOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeline = remember { Animatable(0f) }
    val skipFade = remember { Animatable(1f) }
    var isSkipping by remember { mutableStateOf(false) }
    var finishedEmitted by remember { mutableStateOf(false) }
    val skipLabel = stringResource(R.string.cd_skip_splash)

    fun emitFinishedOnce() {
        if (!finishedEmitted) {
            finishedEmitted = true
            onFinished()
        }
    }

    LaunchedEffect(Unit) {
        timeline.animateTo(
            targetValue = SplashTimings.TOTAL_SPLASH_MS,
            animationSpec = tween(durationMillis = SplashTimings.TOTAL_SPLASH_MS.toInt(), easing = LinearEasing)
        )
        if (!isSkipping) {
            emitFinishedOnce()
        }
    }

    LaunchedEffect(isSkipping) {
        if (isSkipping) {
            skipFade.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 150, easing = LinearEasing)
            )
            emitFinishedOnce()
        }
    }

    val elapsedMs = timeline.value
    val studioAlpha = 1f - progress(elapsedMs, SplashTimings.STUDIO_FADE_OUT_START_MS, SplashTimings.STUDIO_FADE_OUT_END_MS, EaseReveal)
    val studioScale = 1f - 0.03f * progress(elapsedMs, SplashTimings.STUDIO_FADE_OUT_START_MS, SplashTimings.STUDIO_FADE_OUT_END_MS, EaseReveal)

    val appEnterAlpha = progress(elapsedMs, SplashTimings.APP_FADE_IN_START_MS, SplashTimings.APP_FADE_IN_END_MS, EaseReveal)
    val appExitAlpha = 1f - progress(elapsedMs, SplashTimings.APP_EXIT_START_MS, SplashTimings.APP_EXIT_END_MS, EaseReveal)
    val appAlpha = appEnterAlpha * appExitAlpha
    val appLocalMs = (elapsedMs - SplashTimings.APP_FADE_IN_START_MS).coerceAtLeast(0f)
    val appScale = (0.97f + 0.03f * appEnterAlpha) * (1f + 0.02f * (1f - appExitAlpha))

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DriftSplashBackground)
            .graphicsLayer { alpha = skipFade.value }
            .semantics { isTraversalGroup = true }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = skipLabel
            ) {
                isSkipping = true
            }
            .testTag("splash_sequence_overlay")
    ) {
        if (studioAlpha > 0.005f && elapsedMs < SplashTimings.STUDIO_FADE_OUT_END_MS + 16f) {
            BrgvLabsSplashContent(
                localMs = elapsedMs,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = studioAlpha
                        scaleX = studioScale
                        scaleY = studioScale
                    }
            )
        }

        if (elapsedMs >= SplashTimings.APP_FADE_IN_START_MS - 16f && appAlpha > 0.005f) {
            DriftSoundSplashContent(
                localMs = appLocalMs,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = appAlpha
                        scaleX = appScale
                        scaleY = appScale
                    }
            )
        }
    }
}

@Composable
private fun BrgvLabsSplashContent(
    localMs: Float,
    modifier: Modifier = Modifier
) {
    val logoDescription = stringResource(R.string.cd_splash_brgv_logo)
    val brandPrimary = stringResource(R.string.splash_studio_primary)
    val brandSecondary = stringResource(R.string.splash_studio_secondary)
    val taglineText = stringResource(R.string.splash_studio_tagline)

    val glowIn = progress(localMs, 20f, 260f, EaseReveal)
    val glowPulse = if (localMs > 500f) {
        0.90f + 0.10f * sin(((localMs - 500f) / 680f) * PI).toFloat()
    } else 1f
    val dotPop = progress(localMs, 20f, 210f, EasePop)
    val outerDraw = progress(localMs, 70f, 420f, EaseDraw)
    val innerDraw = progress(localMs, 180f, 500f, EaseDraw)
    val innerFill = progress(localMs, 350f, 560f, EaseReveal)
    val settleProgress = progress(localMs, 450f, 700f, EaseReveal)
    val titleProgress = progress(localMs, 500f, 740f, EaseReveal)
    val tagProgress = progress(localMs, 600f, 840f, EaseReveal)

    BoxWithConstraints(
        modifier = modifier
            .background(BrgvBackground)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        val isWide = maxWidth >= 520.dp
        val density = LocalDensity.current

        if (isWide) {
            var textGroupWidthPx by remember { mutableStateOf(0) }
            val gap = 30.dp
            val gapPx = with(density) { gap.toPx() }
            val startShiftPx = if (textGroupWidthPx > 0) (textGroupWidthPx + gapPx) / 2f else 0f

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                BrgvTriangleEmblem(
                    glowAlpha = glowIn * glowPulse,
                    glowScale = 0.72f + 0.28f * glowIn + (glowPulse - 0.90f) * 0.4f,
                    outerProgress = outerDraw,
                    innerProgress = innerDraw,
                    innerFillAlpha = innerFill,
                    dotScale = dotPop.coerceAtLeast(0f),
                    contentDescription = logoDescription,
                    modifier = Modifier
                        .size(116.dp)
                        .graphicsLayer {
                            translationX = startShiftPx * (1f - settleProgress)
                            val s = 1.04f - 0.04f * settleProgress
                            scaleX = s
                            scaleY = s
                        }
                )
                Spacer(modifier = Modifier.width(gap))
                Box(
                    modifier = Modifier
                        .clipToBounds()
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                ) {
                    BrgvWordmarkBlock(
                        brandPrimary = brandPrimary,
                        brandSecondary = brandSecondary,
                        taglineText = taglineText,
                        titleProgress = titleProgress,
                        tagProgress = tagProgress,
                        horizontal = true,
                        modifier = Modifier.onSizeChanged { textGroupWidthPx = it.width }
                    )
                }
            }
        } else {
            val liftPx = with(density) { 12.dp.toPx() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                BrgvTriangleEmblem(
                    glowAlpha = glowIn * glowPulse,
                    glowScale = 0.72f + 0.28f * glowIn + (glowPulse - 0.90f) * 0.4f,
                    outerProgress = outerDraw,
                    innerProgress = innerDraw,
                    innerFillAlpha = innerFill,
                    dotScale = dotPop.coerceAtLeast(0f),
                    contentDescription = logoDescription,
                    modifier = Modifier
                        .size(112.dp)
                        .graphicsLayer {
                            translationY = liftPx * (1f - settleProgress)
                            val s = 1.05f - 0.05f * settleProgress
                            scaleX = s
                            scaleY = s
                        }
                )
                Spacer(modifier = Modifier.height(22.dp))
                BrgvWordmarkBlock(
                    brandPrimary = brandPrimary,
                    brandSecondary = brandSecondary,
                    taglineText = taglineText,
                    titleProgress = titleProgress,
                    tagProgress = tagProgress,
                    horizontal = false
                )
            }
        }
    }
}

@Composable
private fun BrgvWordmarkBlock(
    brandPrimary: String,
    brandSecondary: String,
    taglineText: String,
    titleProgress: Float,
    tagProgress: Float,
    horizontal: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scaleFactor = effectiveSplashFontScaleFactor(density.fontScale)
    val slideOffsetPx = with(density) { (if (horizontal) 24.dp else 14.dp).toPx() }
    val tagSlidePx = with(density) { 10.dp.toPx() }
    val titleSize = (if (horizontal) 54f else 42f).let { (it * scaleFactor).sp }
    val tagSize = (if (horizontal) 15f else 12f).let { (it * scaleFactor).sp }
    val baseTagSpacing = if (horizontal) 6.5f else if (density.fontScale > 1.15f) 3.4f else 5.0f
    val tagSpacing = (baseTagSpacing + (1f - tagProgress) * 2.4f) * scaleFactor

    Column(
        modifier = modifier,
        horizontalAlignment = if (horizontal) Alignment.Start else Alignment.CenterHorizontally
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        brush = Brush.verticalGradient(listOf(BrgvTextTop, BrgvTextBottom)),
                        fontWeight = FontWeight.ExtraBold
                    )
                ) {
                    append(brandPrimary)
                }
                withStyle(
                    SpanStyle(
                        color = BrgvLabsSub,
                        fontWeight = FontWeight.SemiBold
                    )
                ) {
                    append(" ")
                    append(brandSecondary)
                }
            },
            style = TextStyle(
                fontFamily = NotoSansFontFamily,
                fontSize = titleSize,
                letterSpacing = (-0.8 * scaleFactor).sp,
                lineHeight = titleSize
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer {
                alpha = titleProgress
                if (horizontal) {
                    translationX = -slideOffsetPx * (1f - titleProgress)
                } else {
                    translationY = slideOffsetPx * (1f - titleProgress)
                }
            }
        )
        Spacer(modifier = Modifier.height(if (horizontal) 10.dp else 8.dp))
        Text(
            text = taglineText,
            style = TextStyle(
                fontFamily = NotoSansFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = tagSize,
                letterSpacing = tagSpacing.sp,
                color = BrgvTagline
            ),
            textAlign = if (horizontal) TextAlign.Start else TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer {
                alpha = tagProgress
                translationY = tagSlidePx * (1f - tagProgress)
            }
        )
    }
}

@Composable
private fun BrgvTriangleEmblem(
    glowAlpha: Float,
    glowScale: Float,
    outerProgress: Float,
    innerProgress: Float,
    innerFillAlpha: Float,
    dotScale: Float,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val outerPath = remember {
        Path().apply {
            moveTo(60f, 12f)
            lineTo(108f, 95f)
            lineTo(12f, 95f)
            close()
        }
    }
    val innerPath = remember {
        Path().apply {
            moveTo(60f, 38.5f)
            lineTo(85f, 81.7f)
            lineTo(35f, 81.7f)
            close()
        }
    }
    val outerMeasure = remember { PathMeasure().apply { setPath(outerPath, forceClosed = true) } }
    val innerMeasure = remember { PathMeasure().apply { setPath(innerPath, forceClosed = true) } }
    val outerSegment = remember { Path() }
    val innerSegment = remember { Path() }

    Canvas(
        modifier = modifier
            .aspectRatio(120f / 110f)
            .semantics { this.contentDescription = contentDescription }
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val scale = minOf(size.width / 120f, size.height / 110f)
        val offsetX = (size.width - 120f * scale) / 2f
        val offsetY = (size.height - 110f * scale) / 2f

        // Ambient violet halo behind the triangle emblem.
        if (glowAlpha > 0.005f) {
            val haloRadius = minOf(size.width, size.height) * 0.96f * glowScale
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(BrgvGlow.copy(alpha = 0.42f * glowAlpha), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 0.56f),
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = Offset(size.width / 2f, size.height * 0.56f)
            )
        }

        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            if (outerProgress > 0.005f) {
                outerSegment.reset()
                outerMeasure.getSegment(0f, outerMeasure.length * outerProgress, outerSegment, true)
                drawPath(
                    path = outerSegment,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0f to BrgvOuterStart,
                            0.55f to BrgvOuterMid,
                            1f to BrgvOuterEnd
                        ),
                        start = Offset(12f, 12f),
                        end = Offset(108f, 95f)
                    ),
                    style = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            if (innerFillAlpha > 0.005f) {
                drawPath(
                    path = innerPath,
                    color = BrgvInnerFill.copy(alpha = 0.16f * innerFillAlpha)
                )
            }

            if (innerProgress > 0.005f) {
                innerSegment.reset()
                innerMeasure.getSegment(0f, innerMeasure.length * innerProgress, innerSegment, true)
                // Soft outer neon glow pass matching the HTML drop-shadow.
                drawPath(
                    path = innerSegment,
                    color = BrgvInnerGlow.copy(alpha = 0.34f),
                    style = Stroke(width = 9.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = innerSegment,
                    color = BrgvInnerStroke,
                    style = Stroke(width = 3.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            if (dotScale > 0.01f) {
                drawCircle(
                    color = BrgvDot.copy(alpha = dotScale.coerceIn(0f, 1f)),
                    radius = 8f * dotScale,
                    center = Offset(60f, 67.33f)
                )
            }
        }
    }
}

@Composable
private fun DriftSoundSplashContent(
    localMs: Float,
    modifier: Modifier = Modifier
) {
    val logoDescription = stringResource(R.string.cd_splash_driftsound_logo)
    val appPrimary = stringResource(R.string.splash_app_primary)
    val appSecondary = stringResource(R.string.splash_app_secondary)
    val taglineText = stringResource(R.string.splash_app_tagline)

    val auroraIn = progress(localMs, 0f, 240f, EaseReveal)
    val moonPop = progress(localMs, 40f, 300f, EasePop)
    val wave1Draw = progress(localMs, 150f, 400f, EaseDraw)
    val wave2Draw = progress(localMs, 240f, 500f, EaseDraw)
    val rippleProgress = progress(localMs, 380f, 860f, EaseReveal)
    val settleProgress = progress(localMs, 380f, 640f, EaseReveal)
    val titleProgress = progress(localMs, 440f, 680f, EaseReveal)
    val tagProgress = progress(localMs, 540f, 780f, EaseReveal)

    BoxWithConstraints(
        modifier = modifier
            .background(DriftSplashBackground)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        val isWide = maxWidth >= 520.dp
        val density = LocalDensity.current

        // Soft OLED twilight aurora wash and gentle twinkling stars.
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val maxDim = maxOf(size.width, size.height)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ImmersiveLavenderPrimary.copy(alpha = 0.16f * auroraIn),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.44f, size.height * 0.40f),
                    radius = maxDim * 0.56f
                ),
                radius = maxDim * 0.56f,
                center = Offset(size.width * 0.44f, size.height * 0.40f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ImmersiveTealSecondary.copy(alpha = 0.12f * auroraIn),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.62f, size.height * 0.60f),
                    radius = maxDim * 0.52f
                ),
                radius = maxDim * 0.52f,
                center = Offset(size.width * 0.62f, size.height * 0.60f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ImmersiveGoldTertiary.copy(alpha = 0.06f * auroraIn),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.50f, size.height * 0.50f),
                    radius = maxDim * 0.36f
                ),
                radius = maxDim * 0.36f,
                center = Offset(size.width * 0.50f, size.height * 0.50f)
            )

            SPLASH_STARS.forEach { star ->
                val twinkle = 0.45f + 0.55f * (0.5f + 0.5f * sin(localMs / 360f + star.phase))
                drawCircle(
                    color = DriftMoonTop.copy(alpha = 0.58f * auroraIn * twinkle),
                    radius = star.radiusPx,
                    center = Offset(size.width * star.xFrac, size.height * star.yFrac)
                )
            }
        }

        if (isWide) {
            var textGroupWidthPx by remember { mutableStateOf(0) }
            val gap = 28.dp
            val gapPx = with(density) { gap.toPx() }
            val startShiftPx = if (textGroupWidthPx > 0) (textGroupWidthPx + gapPx) / 2f else 0f

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                DriftMoonWaveEmblem(
                    haloAlpha = auroraIn,
                    moonScale = moonPop.coerceAtLeast(0f),
                    wave1Progress = wave1Draw,
                    wave2Progress = wave2Draw,
                    rippleProgress = rippleProgress,
                    contentDescription = logoDescription,
                    modifier = Modifier
                        .size(116.dp)
                        .graphicsLayer {
                            translationX = startShiftPx * (1f - settleProgress)
                            val s = 1.05f - 0.05f * settleProgress
                            scaleX = s
                            scaleY = s
                        }
                )
                Spacer(modifier = Modifier.width(gap))
                Box(
                    modifier = Modifier
                        .clipToBounds()
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                ) {
                    DriftWordmarkBlock(
                        appPrimary = appPrimary,
                        appSecondary = appSecondary,
                        taglineText = taglineText,
                        titleProgress = titleProgress,
                        tagProgress = tagProgress,
                        horizontal = true,
                        modifier = Modifier.onSizeChanged { textGroupWidthPx = it.width }
                    )
                }
            }
        } else {
            val liftPx = with(density) { 12.dp.toPx() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                DriftMoonWaveEmblem(
                    haloAlpha = auroraIn,
                    moonScale = moonPop.coerceAtLeast(0f),
                    wave1Progress = wave1Draw,
                    wave2Progress = wave2Draw,
                    rippleProgress = rippleProgress,
                    contentDescription = logoDescription,
                    modifier = Modifier
                        .size(114.dp)
                        .graphicsLayer {
                            translationY = liftPx * (1f - settleProgress)
                            val s = 1.06f - 0.06f * settleProgress
                            scaleX = s
                            scaleY = s
                        }
                )
                Spacer(modifier = Modifier.height(22.dp))
                DriftWordmarkBlock(
                    appPrimary = appPrimary,
                    appSecondary = appSecondary,
                    taglineText = taglineText,
                    titleProgress = titleProgress,
                    tagProgress = tagProgress,
                    horizontal = false
                )
            }
        }
    }
}

@Composable
private fun DriftWordmarkBlock(
    appPrimary: String,
    appSecondary: String,
    taglineText: String,
    titleProgress: Float,
    tagProgress: Float,
    horizontal: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scaleFactor = effectiveSplashFontScaleFactor(density.fontScale)
    val slideOffsetPx = with(density) { (if (horizontal) 24.dp else 14.dp).toPx() }
    val tagSlidePx = with(density) { 10.dp.toPx() }
    val titleSize = (if (horizontal) 52f else 42f).let { (it * scaleFactor).sp }
    val tagSize = (if (horizontal) 14f else 11.5f).let { (it * scaleFactor).sp }
    val baseTagSpacing = if (horizontal) 5.5f else if (density.fontScale > 1.15f) 2.8f else 4.0f
    val tagSpacing = (baseTagSpacing + (1f - tagProgress) * 2.2f) * scaleFactor

    Column(
        modifier = modifier,
        horizontalAlignment = if (horizontal) Alignment.Start else Alignment.CenterHorizontally
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        brush = Brush.verticalGradient(listOf(DriftMoonTop, DriftMoonBottom)),
                        fontWeight = FontWeight.Bold
                    )
                ) {
                    append(appPrimary)
                }
                withStyle(
                    SpanStyle(
                        brush = Brush.verticalGradient(
                            listOf(ImmersiveLavenderPrimary, ImmersiveTealSecondary)
                        ),
                        fontWeight = FontWeight.Medium
                    )
                ) {
                    append(appSecondary)
                }
            },
            style = TextStyle(
                fontFamily = OutfitFontFamily,
                fontSize = titleSize,
                letterSpacing = (-0.6 * scaleFactor).sp,
                lineHeight = titleSize
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer {
                alpha = titleProgress
                if (horizontal) {
                    translationX = -slideOffsetPx * (1f - titleProgress)
                } else {
                    translationY = slideOffsetPx * (1f - titleProgress)
                }
            }
        )
        Spacer(modifier = Modifier.height(if (horizontal) 10.dp else 8.dp))
        Text(
            text = taglineText,
            style = TextStyle(
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = tagSize,
                letterSpacing = tagSpacing.sp,
                color = ImmersiveTealSecondary
            ),
            textAlign = if (horizontal) TextAlign.Start else TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.graphicsLayer {
                alpha = tagProgress
                translationY = tagSlidePx * (1f - tagProgress)
            }
        )
    }
}

@Composable
private fun DriftMoonWaveEmblem(
    haloAlpha: Float,
    moonScale: Float,
    wave1Progress: Float,
    wave2Progress: Float,
    rippleProgress: Float,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    // Exact crescent moon and wave geometry matching ic_stat_driftsound.xml (24x24 viewport).
    val moonPath = remember {
        Path().apply {
            moveTo(11.6f, 3.2f)
            cubicTo(7.1f, 3.7f, 3.7f, 7.5f, 3.7f, 12.1f)
            cubicTo(3.7f, 17.0f, 7.7f, 21.0f, 12.6f, 21.0f)
            cubicTo(16.0f, 21.0f, 19.0f, 19.1f, 20.5f, 16.2f)
            cubicTo(19.8f, 16.4f, 19.1f, 16.5f, 18.3f, 16.5f)
            cubicTo(14.0f, 16.5f, 10.5f, 13.0f, 10.5f, 8.7f)
            cubicTo(10.5f, 6.7f, 11.3f, 4.8f, 12.6f, 3.4f)
            cubicTo(12.3f, 3.3f, 11.9f, 3.2f, 11.6f, 3.2f)
            close()
        }
    }
    val wave1Path = remember {
        Path().apply {
            moveTo(15.8f, 7.2f)
            cubicTo(17.4f, 8.0f, 18.4f, 9.6f, 18.4f, 11.4f)
        }
    }
    val wave2Path = remember {
        Path().apply {
            moveTo(17.6f, 4.6f)
            cubicTo(20.2f, 5.9f, 21.8f, 8.5f, 21.8f, 11.4f)
        }
    }
    val wave1Measure = remember { PathMeasure().apply { setPath(wave1Path, forceClosed = false) } }
    val wave2Measure = remember { PathMeasure().apply { setPath(wave2Path, forceClosed = false) } }
    val wave1Segment = remember { Path() }
    val wave2Segment = remember { Path() }

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .semantics { this.contentDescription = contentDescription }
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val scale = minOf(size.width, size.height) / 26f
        val offsetX = (size.width - 24f * scale) / 2f
        val offsetY = (size.height - 24f * scale) / 2f

        // Warm moonlit halo blending into lavender twilight.
        if (haloAlpha > 0.005f) {
            val haloCenter = Offset(size.width * 0.46f, size.height * 0.50f)
            val haloRadius = minOf(size.width, size.height) * 0.90f * (0.76f + 0.24f * haloAlpha)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        DriftHaloWarm.copy(alpha = 0.24f * haloAlpha),
                        ImmersiveLavenderPrimary.copy(alpha = 0.14f * haloAlpha),
                        Color.Transparent
                    ),
                    center = haloCenter,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = haloCenter
            )
        }

        // Gentle expanding sleep ripple halo ring.
        if (rippleProgress > 0.01f && rippleProgress < 0.99f) {
            val r = minOf(size.width, size.height) * (0.34f + 0.36f * rippleProgress)
            val ringAlpha = (1f - rippleProgress) * 0.28f
            drawCircle(
                color = ImmersiveTealSecondary.copy(alpha = ringAlpha),
                radius = r,
                center = Offset(size.width * 0.50f, size.height * 0.50f),
                style = Stroke(width = 2.2f)
            )
        }

        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            if (moonScale > 0.01f) {
                withTransform({
                    scale(scaleX = moonScale, scaleY = moonScale, pivot = Offset(11.5f, 12.1f))
                }) {
                    drawPath(
                        path = moonPath,
                        color = ImmersiveLavenderPrimary.copy(alpha = 0.22f * moonScale.coerceIn(0f, 1f)),
                        style = Stroke(width = 1.6f, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = moonPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(DriftMoonTop, DriftMoonBottom),
                            startY = 3.2f,
                            endY = 21.0f
                        ),
                        alpha = moonScale.coerceIn(0f, 1f)
                    )
                }
            }

            if (wave1Progress > 0.005f) {
                wave1Segment.reset()
                wave1Measure.getSegment(0f, wave1Measure.length * wave1Progress, wave1Segment, true)
                drawPath(
                    path = wave1Segment,
                    color = ImmersiveLavenderPrimary.copy(alpha = 0.32f),
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = wave1Segment,
                    brush = Brush.linearGradient(
                        colors = listOf(ImmersiveLavenderPrimary, ImmersiveTealSecondary),
                        start = Offset(15.8f, 7.2f),
                        end = Offset(18.4f, 11.4f)
                    ),
                    style = Stroke(width = 1.65f, cap = StrokeCap.Round)
                )
            }

            if (wave2Progress > 0.005f) {
                wave2Segment.reset()
                wave2Measure.getSegment(0f, wave2Measure.length * wave2Progress, wave2Segment, true)
                drawPath(
                    path = wave2Segment,
                    color = ImmersiveTealSecondary.copy(alpha = 0.28f),
                    style = Stroke(width = 3.0f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = wave2Segment,
                    brush = Brush.linearGradient(
                        colors = listOf(ImmersiveTealSecondary, ImmersiveLavenderPrimary),
                        start = Offset(17.6f, 4.6f),
                        end = Offset(21.8f, 11.4f)
                    ),
                    style = Stroke(width = 1.55f, cap = StrokeCap.Round)
                )
            }
        }
    }
}

private fun progress(
    elapsedMs: Float,
    startMs: Float,
    endMs: Float,
    easing: CubicBezierEasing
): Float {
    if (elapsedMs <= startMs) return 0f
    if (elapsedMs >= endMs) return 1f
    val raw = (elapsedMs - startMs) / (endMs - startMs)
    return easing.transform(raw.coerceIn(0f, 1f))
}
