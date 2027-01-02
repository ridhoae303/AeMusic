package app.exmusic.exilonium.ui.components.themed

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.core.ui.favoritesIcon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private data class LikeParticle(
    val angle: Float,
    val distance: Float,
    val size: Float,
    val rotation: Float,
    val kind: Int,
    val colorIndex: Int,
    val delay: Float
)

@Composable
internal fun LikeBurstEffect(
    trigger: Int,
    modifier: Modifier = Modifier
) {
    if (trigger == 0) return

    val palette = LocalAppearance.current.colorPalette
    val progress = remember { Animatable(1f) }
    val particles = remember(trigger) {
        val source = Random(Random.nextInt())
        List(20) {
            LikeParticle(
                angle = source.nextFloat() * (2f * PI.toFloat()),
                distance = 0.28f + source.nextFloat() * 0.72f,
                size = 2.5f + source.nextFloat() * 5f,
                rotation = source.nextFloat() * 360f,
                kind = source.nextInt(4),
                colorIndex = source.nextInt(3),
                delay = source.nextFloat() * 0.2f
            )
        }
    }

    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing)
        )
    }

    Canvas(modifier = modifier) {
        val t = progress.value
        if (t >= 1f) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = min(size.width, size.height) * 0.46f
        val colors = listOf(palette.accent, palette.favoritesIcon, palette.textSecondary)

        particles.forEach { particle ->
            val localT = ((t - particle.delay) / (1f - particle.delay)).coerceIn(0f, 1f)
            if (localT <= 0f) return@forEach
            val fade = (1f - localT).coerceIn(0f, 1f)
            val distance = radius * particle.distance * localT
            val point = Offset(
                center.x + cos(particle.angle) * distance,
                center.y + sin(particle.angle) * distance
            )
            val color = colors[particle.colorIndex].copy(alpha = fade)
            val particleSize = particle.size.dp.toPx() * (1f - localT * 0.25f)

            when (particle.kind) {
                0 -> rotate(particle.rotation + localT * 220f, point) {
                    drawRect(
                        color = color,
                        topLeft = Offset(point.x - particleSize * 0.35f, point.y - particleSize),
                        size = Size(particleSize * 0.7f, particleSize * 2f)
                    )
                }
                1 -> {
                    val half = particleSize * 0.5f
                    val path = Path().apply {
                        moveTo(point.x, point.y + half)
                        cubicTo(point.x - particleSize * 1.6f, point.y - half, point.x - half, point.y - particleSize * 1.2f, point.x, point.y - half * 0.25f)
                        cubicTo(point.x + half, point.y - particleSize * 1.2f, point.x + particleSize * 1.6f, point.y - half, point.x, point.y + half)
                        close()
                    }
                    drawPath(path, color)
                }
                2 -> drawCircle(
                    color = color,
                    radius = particleSize * (0.55f + localT * 0.2f),
                    center = point,
                    style = Stroke(width = (1.1f + particle.size * 0.12f).dp.toPx())
                )
                else -> {
                    val inner = particleSize * 0.18f
                    val outer = particleSize * 1.65f
                    drawLine(
                        color = color,
                        start = Offset(point.x - inner, point.y),
                        end = Offset(point.x + outer, point.y),
                        strokeWidth = (1f + particle.size * 0.1f).dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = color,
                        start = Offset(point.x, point.y - inner),
                        end = Offset(point.x, point.y + outer),
                        strokeWidth = (1f + particle.size * 0.1f).dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}


private data class CelebrationParticle(
    val x: Float,
    val startY: Float,
    val drift: Float,
    val rise: Float,
    val size: Float,
    val rotation: Float,
    val spin: Float,
    val colorIndex: Int,
    val shape: Int
)

/** Full-screen, non-interactive confetti shown when the library reaches a like milestone. */
@Composable
internal fun LikeMilestoneConfettiEffect(
    trigger: Int,
    modifier: Modifier = Modifier
) {
    if (trigger == 0) return

    val palette = LocalAppearance.current.colorPalette
    val progress = remember { Animatable(1f) }
    val particles = remember(trigger) {
        val random = Random(trigger * 7919 + Random.nextInt())
        List(64) {
            CelebrationParticle(
                x = 0.04f + random.nextFloat() * 0.92f,
                startY = 0.38f + random.nextFloat() * 0.48f,
                drift = (random.nextFloat() - 0.5f) * 0.44f,
                rise = 0.22f + random.nextFloat() * 0.62f,
                size = 3.5f + random.nextFloat() * 7.5f,
                rotation = random.nextFloat() * 360f,
                spin = (random.nextFloat() - 0.5f) * 900f,
                colorIndex = random.nextInt(4),
                shape = random.nextInt(3)
            )
        }
    }

    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1_450, easing = FastOutSlowInEasing)
        )
    }

    Canvas(modifier = modifier) {
        val t = progress.value
        if (t >= 1f) return@Canvas
        val colors = listOf(
            palette.accent,
            palette.favoritesIcon,
            palette.text,
            palette.textSecondary
        )
        particles.forEachIndexed { index, particle ->
            val phase = ((t - (index % 9) * 0.012f) / 0.91f).coerceIn(0f, 1f)
            if (phase <= 0f) return@forEachIndexed
            val x = (particle.x + particle.drift * phase) * size.width
            val y = (particle.startY - particle.rise * phase + 0.42f * phase * phase) * size.height
            val alpha = (1f - phase).coerceIn(0f, 1f)
            val edge = particle.size.dp.toPx() * (1f - phase * 0.28f)
            val color = colors[particle.colorIndex].copy(alpha = alpha)
            rotate(particle.rotation + particle.spin * phase, Offset(x, y)) {
                when (particle.shape) {
                    0 -> drawRect(
                        color = color,
                        topLeft = Offset(x - edge * 0.32f, y - edge),
                        size = Size(edge * 0.64f, edge * 2f)
                    )
                    1 -> drawCircle(color = color, radius = edge * 0.48f, center = Offset(x, y))
                    else -> {
                        drawLine(
                            color = color,
                            start = Offset(x - edge * 0.7f, y),
                            end = Offset(x + edge * 0.7f, y),
                            strokeWidth = (edge * 0.32f).coerceAtLeast(1f),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = color,
                            start = Offset(x, y - edge * 0.7f),
                            end = Offset(x, y + edge * 0.7f),
                            strokeWidth = (edge * 0.32f).coerceAtLeast(1f),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
    }
}
