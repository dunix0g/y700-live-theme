package local.y700.livetheme.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import local.y700.livetheme.core.PackParser
import local.y700.livetheme.core.ThemeVariant

/**
 * AD-2 interlocking prism + wave-aperture brand emblem matching fg_ic_launcher.xml.
 */
@Composable
fun Ad2BrandEmblem(
    blade: Color,
    quartzFill: Color,
    quartzRim: Color,
    core: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)
        val u = s / 108f

        // Layer 1: Smoked Monet Quartz interlocking hexagon prism (split around wave blade)
        val topHex = Path().apply {
            moveTo(54f * u, 16f * u)
            lineTo(86f * u, 34f * u)
            lineTo(86f * u, 57f * u)
            lineTo(74f * u, 50f * u)
            lineTo(74f * u, 41f * u)
            lineTo(54f * u, 30f * u)
            lineTo(34f * u, 41f * u)
            lineTo(34f * u, 52f * u)
            lineTo(22f * u, 45f * u)
            lineTo(22f * u, 34f * u)
            close()
        }
        val botHex = Path().apply {
            moveTo(22f * u, 65f * u)
            lineTo(34f * u, 71f * u)
            lineTo(54f * u, 82f * u)
            lineTo(74f * u, 71f * u)
            lineTo(86f * u, 77f * u)
            lineTo(54f * u, 95f * u)
            lineTo(22f * u, 77f * u)
            close()
        }
        drawPath(topHex, quartzFill.copy(alpha = 0.38f))
        drawPath(topHex, quartzRim.copy(alpha = 0.56f), style = Stroke(width = 1.6f * u, join = StrokeJoin.Round))
        drawPath(botHex, quartzFill.copy(alpha = 0.38f))
        drawPath(botHex, quartzRim.copy(alpha = 0.56f), style = Stroke(width = 1.6f * u, join = StrokeJoin.Round))

        // Layer 2: Solid AD-2 wave-aperture blade
        val bladePath = Path().apply {
            moveTo(16f * u, 59f * u)
            cubicTo(29f * u, 59f * u, 34f * u, 37f * u, 45f * u, 37f * u)
            cubicTo(55f * u, 37f * u, 58f * u, 72f * u, 68f * u, 72f * u)
            cubicTo(76f * u, 72f * u, 81f * u, 63f * u, 90f * u, 58f * u)
        }
        drawPath(
            path = bladePath,
            color = blade,
            style = Stroke(width = 11.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Layer 3 & 4: Soft neon halo + pinpoint tertiary signal core
        val coreCenter = Offset(74f * u, 37f * u)
        drawCircle(color = core.copy(alpha = 0.28f), radius = 10.5f * u, center = coreCenter)
        drawCircle(color = core, radius = 6.2f * u, center = coreCenter)
    }
}

/**
 * High-craft Compose Canvas mini-shader preview header for each of the 5 theme engine packs.
 */
@Composable
fun PackSceneBanner(
    packId: String,
    firstVariant: ThemeVariant?,
    modifier: Modifier = Modifier,
) {
    val fallback1 = Color(PackParser.hexToArgbInt(firstVariant?.colors?.primary ?: "#8A56AC", 0xFF8A56AC.toInt()))
    val fallback2 = Color(PackParser.hexToArgbInt(firstVariant?.colors?.secondary ?: "#F59E0B", 0xFFF59E0B.toInt()))
    val fallback3 = Color(PackParser.hexToArgbInt(firstVariant?.colors?.tertiary ?: "#7BD0FF", 0xFF7BD0FF.toInt()))

    Canvas(modifier = modifier.clip(RoundedCornerShape(14.dp))) {
        val fw = size.width
        val fh = size.height

        when (packId) {
            "gallery" -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF2E1652), Color(0xFF933778), Color(0xFFF3A441)),
                        start = Offset.Zero,
                        end = Offset(fw, fh),
                    ),
                )
                // Warm twilight sun glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xCCFDE68A), Color(0x00FDE68A)),
                        center = Offset(fw * 0.78f, fh * 0.34f),
                        radius = fh * 0.48f,
                    ),
                    radius = fh * 0.48f,
                    center = Offset(fw * 0.78f, fh * 0.34f),
                )
                drawCircle(
                    color = Color(0xFFFDF0B4),
                    radius = fh * 0.14f,
                    center = Offset(fw * 0.78f, fh * 0.34f),
                )
                // Layered skyline silhouettes
                drawRect(Color(0xCC1E1032), Offset(fw * 0.06f, fh * 0.46f), Size(fw * 0.14f, fh * 0.54f))
                drawRect(Color(0xE026153F), Offset(fw * 0.22f, fh * 0.26f), Size(fw * 0.18f, fh * 0.74f))
                drawRect(Color(0xD61A0E2C), Offset(fw * 0.43f, fh * 0.52f), Size(fw * 0.14f, fh * 0.48f))
                drawRect(Color(0xB82E1B4D), Offset(fw * 0.62f, fh * 0.62f), Size(fw * 0.26f, fh * 0.38f))
            }

            "telemetry" -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF0E1117), Color(0xFF1A1713)),
                        start = Offset.Zero,
                        end = Offset(fw, fh),
                    ),
                )
                // Subtle radar ring on right
                drawCircle(
                    color = Color(0x33E8A23A),
                    radius = fh * 0.36f,
                    center = Offset(fw * 0.80f, fh * 0.42f),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
                drawCircle(
                    color = Color(0x55E8A23A),
                    radius = fh * 0.16f,
                    center = Offset(fw * 0.80f, fh * 0.42f),
                    style = Stroke(width = 1.dp.toPx()),
                )
                val waveGlow = Path().apply {
                    moveTo(0f, fh * 0.64f)
                    cubicTo(fw * 0.18f, fh * 0.18f, fw * 0.36f, fh * 0.84f, fw * 0.55f, fh * 0.48f)
                    cubicTo(fw * 0.72f, fh * 0.16f, fw * 0.86f, fh * 0.64f, fw, fh * 0.44f)
                }
                val waveSub = Path().apply {
                    moveTo(0f, fh * 0.76f)
                    cubicTo(fw * 0.22f, fh * 0.48f, fw * 0.48f, fh * 0.86f, fw * 0.72f, fh * 0.62f)
                    cubicTo(fw * 0.86f, fh * 0.48f, fw * 0.94f, fh * 0.72f, fw, fh * 0.74f)
                }
                drawPath(waveGlow, Color(0x44F5B041), style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round))
                drawPath(waveGlow, Color(0xFFFFCA68), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                drawPath(waveSub, Color(0x8838BDF8), style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round))
            }

            "riso" -> {
                drawRect(Color(0xFF1E1A2A))
                val r = fh * 0.34f
                drawCircle(Color(0xCCFB7185), radius = r, center = Offset(fw * 0.32f, fh * 0.52f))
                drawCircle(Color(0xB838BDF8), radius = r, center = Offset(fw * 0.53f, fh * 0.50f))
                drawCircle(Color(0xDDFBBF24), radius = r * 0.72f, center = Offset(fw * 0.70f, fh * 0.42f))
            }

            "tactical" -> {
                drawRect(Color(0xFF13161B))
                val frame = Path().apply {
                    moveTo(fw * 0.08f, fh * 0.20f)
                    lineTo(fw * 0.33f, fh * 0.20f)
                    lineTo(fw * 0.39f, fh * 0.36f)
                    lineTo(fw * 0.39f, fh * 0.80f)
                    lineTo(fw * 0.08f, fh * 0.80f)
                    close()
                }
                drawPath(frame, Color(0x22F59E0B))
                drawPath(frame, Color(0xFFF59E0B), style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Miter))
                drawLine(Color(0xFF64748B), Offset(fw * 0.47f, fh * 0.30f), Offset(fw * 0.90f, fh * 0.30f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color(0xFFF59E0B), Offset(fw * 0.47f, fh * 0.50f), Offset(fw * 0.78f, fh * 0.50f), strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color(0xFF475569), Offset(fw * 0.47f, fh * 0.70f), Offset(fw * 0.85f, fh * 0.70f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }

            "pixel" -> {
                drawRect(Color(0xFF1A132F))
                // Crisp blocky pixel rooftop motif
                drawRect(Color(0xFF3E3563), Offset(fw * 0.10f, fh * 0.56f), Size(fw * 0.12f, fh * 0.44f))
                drawRect(Color(0xFF5D5287), Offset(fw * 0.22f, fh * 0.38f), Size(fw * 0.18f, fh * 0.62f))
                drawRect(Color(0xFFFBBF24), Offset(fw * 0.28f, fh * 0.52f), Size(fw * 0.05f, fh * 0.14f))
                drawRect(Color(0xFF3E3563), Offset(fw * 0.44f, fh * 0.62f), Size(fw * 0.15f, fh * 0.38f))
                drawRect(Color(0xFF4F4478), Offset(fw * 0.64f, fh * 0.48f), Size(fw * 0.14f, fh * 0.52f))
                drawRect(Color(0xFFFB7185), Offset(fw * 0.68f, fh * 0.60f), Size(fw * 0.05f, fh * 0.12f))
                // Pixel moon & stars
                drawRect(Color(0xFFE9E2FF), Offset(fw * 0.76f, fh * 0.16f), Size(fw * 0.08f, fh * 0.20f))
                drawRect(Color(0xCCFDE68A), Offset(fw * 0.52f, fh * 0.20f), Size(fw * 0.03f, fh * 0.08f))
            }

            else -> {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(fallback1, fallback2, fallback3),
                        start = Offset.Zero,
                        end = Offset(fw, fh),
                    ),
                )
            }
        }
    }
}

/**
 * 4 genuine zero-box 4-layer AD-2 vector icons (Antigravity, Gemini, Gallery, Termux)
 * demonstrating live Monet recoloring inside the Studio linkage preview stage.
 */
@Composable
fun Ad2MiniIconsPreview(
    blade: Color,
    quartzFill: Color,
    quartzRim: Color,
    core: Color,
    iconSize: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Antigravity (A-arch blade + quartz inner bridge + center pinpoint core)
        Canvas(modifier = Modifier.size(iconSize)) {
            val u = size.minDimension / 108f
            val quartz = Path().apply {
                moveTo(30f * u, 68f * u)
                lineTo(78f * u, 68f * u)
                lineTo(84f * u, 82f * u)
                lineTo(24f * u, 82f * u)
                close()
            }
            drawPath(quartz, quartzFill.copy(alpha = 0.40f))
            drawPath(quartz, quartzRim.copy(alpha = 0.52f), style = Stroke(width = 1.6f * u))

            val arch = Path().apply {
                moveTo(22f * u, 86f * u)
                cubicTo(34f * u, 30f * u, 44f * u, 16f * u, 54f * u, 16f * u)
                cubicTo(64f * u, 16f * u, 74f * u, 30f * u, 86f * u, 86f * u)
                lineTo(70f * u, 86f * u)
                cubicTo(63f * u, 56f * u, 59f * u, 44f * u, 54f * u, 44f * u)
                cubicTo(49f * u, 44f * u, 45f * u, 56f * u, 38f * u, 86f * u)
                close()
            }
            drawPath(arch, blade)
            drawCircle(core.copy(alpha = 0.28f), 11f * u, Offset(54f * u, 34f * u))
            drawCircle(core, 6.5f * u, Offset(54f * u, 34f * u))
        }

        // 2. Gemini (4-point blade star + quartz diamond halo + center signal core)
        Canvas(modifier = Modifier.size(iconSize)) {
            val u = size.minDimension / 108f
            val quartz = Path().apply {
                moveTo(54f * u, 24f * u)
                lineTo(84f * u, 54f * u)
                lineTo(54f * u, 84f * u)
                lineTo(24f * u, 54f * u)
                close()
            }
            drawPath(quartz, quartzFill.copy(alpha = 0.36f))
            drawPath(quartz, quartzRim.copy(alpha = 0.52f), style = Stroke(width = 1.6f * u))

            val star = Path().apply {
                moveTo(54f * u, 12f * u)
                quadraticTo(56f * u, 52f * u, 96f * u, 54f * u)
                quadraticTo(56f * u, 56f * u, 54f * u, 96f * u)
                quadraticTo(52f * u, 56f * u, 12f * u, 54f * u)
                quadraticTo(52f * u, 52f * u, 54f * u, 12f * u)
                close()
            }
            drawPath(star, blade)
            drawCircle(core.copy(alpha = 0.28f), 13.5f * u, Offset(54f * u, 54f * u))
            drawCircle(core, 8.2f * u, Offset(54f * u, 54f * u))
        }

        // 3. Gallery (smoked quartz rear peak + sharp front peak + night crescent core)
        Canvas(modifier = Modifier.size(iconSize)) {
            val u = size.minDimension / 108f
            val rearPeak = Path().apply {
                moveTo(64f * u, 42f * u)
                lineTo(94f * u, 84f * u)
                lineTo(66f * u, 84f * u)
                lineTo(54f * u, 60f * u)
                close()
            }
            drawPath(rearPeak, quartzFill.copy(alpha = 0.42f))
            drawPath(rearPeak, quartzRim.copy(alpha = 0.54f), style = Stroke(width = 1.6f * u, join = StrokeJoin.Round))

            val frontPeak = Path().apply {
                moveTo(44f * u, 38f * u)
                lineTo(74f * u, 84f * u)
                lineTo(14f * u, 84f * u)
                close()
            }
            drawPath(frontPeak, blade)
            drawCircle(core.copy(alpha = 0.28f), 12f * u, Offset(76f * u, 30f * u))
            drawCircle(core, 7.2f * u, Offset(76f * u, 30f * u))
        }

        // 4. Termux (sharp > chevron blade + frosted quartz echo + glowing _ underscore core)
        Canvas(modifier = Modifier.size(iconSize)) {
            val u = size.minDimension / 108f
            val echo = Path().apply {
                moveTo(42f * u, 26f * u)
                lineTo(68f * u, 52f * u)
                lineTo(42f * u, 78f * u)
            }
            drawPath(
                echo,
                quartzFill.copy(alpha = 0.42f),
                style = Stroke(width = 12f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val chevron = Path().apply {
                moveTo(18f * u, 26f * u)
                lineTo(46f * u, 52f * u)
                lineTo(18f * u, 78f * u)
            }
            drawPath(
                chevron,
                blade,
                style = Stroke(width = 14f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawRoundRect(
                color = core.copy(alpha = 0.26f),
                topLeft = Offset(55f * u, 68f * u),
                size = Size(39f * u, 20f * u),
                cornerRadius = CornerRadius(10f * u, 10f * u),
            )
            drawRoundRect(
                color = core,
                topLeft = Offset(58f * u, 72f * u),
                size = Size(33f * u, 12f * u),
                cornerRadius = CornerRadius(6f * u, 6f * u),
            )
        }
    }
}
