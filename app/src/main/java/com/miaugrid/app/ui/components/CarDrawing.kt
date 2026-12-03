package com.miaugrid.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import com.miaugrid.app.ui.graphics.GraphicsCache
import com.miaugrid.app.ui.graphics.renderBitmap
import com.miaugrid.app.ui.theme.Metal
import com.miaugrid.core.settings.CarBody
import com.miaugrid.core.settings.CarDecal
import com.miaugrid.core.settings.CarStyle

/** Aparência pronta para desenhar. */
data class CarLook(
    val body: CarBody,
    val color: Color,
    val accent: Color,
    val decal: CarDecal = CarDecal.NONE,
    val number: Int = 0,
)

fun CarStyle.toLook() = CarLook(body, Color(bodyColor), Color(accentColor), decal, number)

private val Glass = Color(0xFF1E2A3A)
private val GlassLight = Color(0xFF4A6280)
private val GlassDeep = Color(0xFF0E141D)
private val Tire = Color(0xFF16161C)
private val Headlight = Color(0xFFFFF3B0)
private val Taillight = Color(0xFFE53935)

/** Chave do carro pré-renderizado: aparência, tamanho em pixels e densidade. */
private data class CarSpriteKey(val look: CarLook, val px: Int, val locked: Boolean, val withText: Boolean, val density: Float)

/** Acima disto o carro é desenhado direto em vetor (imagem grande demais para guardar). */
private const val MAX_SPRITE_PX = 420

/**
 * Carrinho original visto de cima, com pintura metálica. Aponta para cima quando
 * [rotation] = 0. [length] é o comprimento em pixels.
 *
 * Cada combinação de aparência e tamanho é desenhada uma única vez numa imagem (ver
 * [GraphicsCache]); nos quadros seguintes a imagem só é copiada, girada e esmaecida.
 */
fun DrawScope.drawCar(
    center: Offset,
    length: Float,
    look: CarLook,
    rotation: Float = 0f,
    alpha: Float = 1f,
    textMeasurer: TextMeasurer? = null,
    locked: Boolean = false,
) {
    if (length <= 0f || alpha <= 0f) return
    val px = Math.round(length)
    if (px > MAX_SPRITE_PX || px < 4) {
        rotate(rotation, pivot = center) {
            CarPainter(this, center, length, alpha).paint(look, textMeasurer, locked)
        }
        return
    }
    val sprite = carSprite(look, px, locked, textMeasurer, density)
    val half = sprite.width / 2f
    rotate(rotation, pivot = center) {
        drawImage(sprite, topLeft = Offset(center.x - half, center.y - half), alpha = alpha.coerceIn(0f, 1f))
    }
}

/** Devolve (e guarda) a imagem do carro; usada também pela tela de carregamento. */
fun carSprite(look: CarLook, px: Int, locked: Boolean, textMeasurer: TextMeasurer?, density: Float): ImageBitmap {
    val key = CarSpriteKey(look, px, locked, textMeasurer != null, density)
    return GraphicsCache.cars.getOrPut(key) {
        val side = GraphicsCache.sizeFor(px.toFloat())
        renderBitmap(side, side, Density(density)) {
            CarPainter(this, Offset(side / 2f, side / 2f), px.toFloat(), 1f).paint(look, textMeasurer, locked)
        }
    }
}

/** Desenha em coordenadas unitárias: x e y entre -0,5 e 0,5 do comprimento; frente em y = -0,5. */
private class CarPainter(val scope: DrawScope, val c: Offset, val l: Float, val a: Float) {

    fun o(x: Float, y: Float) = Offset(c.x + x * l, c.y + y * l)

    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, color: Color, r: Float = 0f) {
        scope.drawRoundRect(color, o(x0, y0), Size((x1 - x0) * l, (y1 - y0) * l), CornerRadius(r * l), alpha = a)
    }

    fun rect(x0: Float, y0: Float, x1: Float, y1: Float, brush: Brush, r: Float = 0f) {
        scope.drawRoundRect(brush, o(x0, y0), Size((x1 - x0) * l, (y1 - y0) * l), CornerRadius(r * l), alpha = a)
    }

    fun strokeRect(x0: Float, y0: Float, x1: Float, y1: Float, color: Color, width: Float, r: Float = 0f) {
        scope.drawRoundRect(color, o(x0, y0), Size((x1 - x0) * l, (y1 - y0) * l), CornerRadius(r * l), alpha = a, style = Stroke(width * l))
    }

    fun circle(x: Float, y: Float, r: Float, color: Color) = scope.drawCircle(color, r * l, o(x, y), alpha = a)

    fun path(vararg pts: Pair<Float, Float>): Path {
        val path = Path()
        pts.forEachIndexed { i, (x, y) -> val p = o(x, y); if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        path.close()
        return path
    }

    fun poly(color: Color, vararg pts: Pair<Float, Float>) = scope.drawPath(path(*pts), color, alpha = a)

    fun poly(brush: Brush, vararg pts: Pair<Float, Float>) = scope.drawPath(path(*pts), brush, alpha = a)

    /** Pintura metálica: o reflexo forma uma faixa clara ao longo do carro, como um cilindro polido. */
    fun paintBrush(base: Color, hw: Float): Brush = Brush.horizontalGradient(
        0f to lerp(base, Color.Black, 0.5f),
        0.16f to lerp(base, Color.Black, 0.12f),
        0.34f to lerp(base, Color.White, 0.5f),
        0.46f to lerp(base, Color.White, 0.18f),
        0.7f to base,
        0.88f to lerp(base, Color.Black, 0.2f),
        1f to lerp(base, Color.Black, 0.55f),
        startX = o(-hw, 0f).x,
        endX = o(hw, 0f).x,
    )

    fun chromeBrushV(y0: Float, y1: Float) = Brush.verticalGradient(Metal.chromeColors, startY = o(0f, y0).y, endY = o(0f, y1).y)

    fun chromeBrushH(x0: Float, x1: Float) = Brush.horizontalGradient(Metal.chromeColors, startX = o(x0, 0f).x, endX = o(x1, 0f).x)

    /** Brilho especular (verniz) em forma de oval. */
    fun gloss(cx: Float, cy: Float, rx: Float, ry: Float, strength: Float) {
        val brush = Brush.radialGradient(listOf(Color.White.copy(alpha = strength), Color.Transparent), center = o(cx, cy), radius = maxOf(rx, ry) * l)
        scope.drawOval(brush, o(cx - rx, cy - ry), Size(2 * rx * l, 2 * ry * l), alpha = a)
    }

    /** Vidro escuro com degradê e um reflexo diagonal. */
    fun glass(vararg pts: Pair<Float, Float>) {
        val ys = pts.map { it.second }
        val brush = Brush.verticalGradient(listOf(GlassLight, Glass, GlassDeep), startY = o(0f, ys.min()).y, endY = o(0f, ys.max()).y)
        poly(brush, *pts)
        val xs = pts.map { it.first }
        val x0 = xs.min(); val x1 = xs.max(); val y0 = ys.min(); val y1 = ys.max()
        scope.drawLine(
            Color.White.copy(alpha = 0.32f), o(x0 + (x1 - x0) * 0.25f, y1), o(x0 + (x1 - x0) * 0.45f, y0),
            strokeWidth = 0.025f * l, alpha = a,
        )
    }

    /** Pneus com calota cromada. */
    fun wheels(hw: Float, front: ClosedFloatingPointRange<Float>, rear: ClosedFloatingPointRange<Float>, out: Float = 0.035f, depth: Float = 0.09f) {
        for (s in listOf(-1f, 1f)) {
            for (range in listOf(front, rear)) {
                val x0 = if (s < 0) -hw - out else hw - depth + out
                rect(x0, range.start, x0 + depth, range.endInclusive, Tire, 0.025f)
                val inset = depth * 0.28f
                val mid = (range.start + range.endInclusive) / 2
                val h = (range.endInclusive - range.start) * 0.22f
                rect(x0 + inset, mid - h, x0 + depth - inset, mid + h, chromeBrushH(x0 + inset, x0 + depth - inset), 0.01f)
            }
        }
    }

    fun shadow(x0: Float, y0: Float, x1: Float, y1: Float, r: Float) {
        rect(x0 + 0.03f, y0 + 0.045f, x1 + 0.03f, y1 + 0.045f, Color.Black.copy(alpha = 0.16f), r + 0.02f)
        rect(x0 + 0.015f, y0 + 0.025f, x1 + 0.015f, y1 + 0.025f, Color.Black.copy(alpha = 0.2f), r)
    }

    /** Carroceria metálica com contorno, para-choques cromados e brilho no capô. */
    fun shell(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, base: Color) {
        rect(x0, y0, x1, y1, paintBrush(base, x1), r)
        strokeRect(x0, y0, x1, y1, lerp(base, Color.Black, 0.6f), 0.012f, r)
        rect(x0 + 0.04f, y0 - 0.008f, x1 - 0.04f, y0 + 0.022f, chromeBrushV(y0 - 0.008f, y0 + 0.022f), 0.012f)
        rect(x0 + 0.05f, y1 - 0.022f, x1 - 0.05f, y1 + 0.006f, chromeBrushV(y1 - 0.022f, y1 + 0.006f), 0.012f)
    }

    fun roof(x0: Float, y0: Float, x1: Float, y1: Float, base: Color, r: Float) {
        val light = lerp(base, Color.White, 0.12f)
        rect(x0, y0, x1, y1, paintBrush(light, x1), r)
        gloss(x0 + (x1 - x0) * 0.35f, y0 + (y1 - y0) * 0.35f, (x1 - x0) * 0.32f, (y1 - y0) * 0.3f, 0.5f)
    }

    fun paint(look: CarLook, measurer: TextMeasurer?, locked: Boolean) {
        val body = look.color
        val shade = lerp(body, Color.Black, 0.22f)
        val roofCenter: Float
        when (look.body) {
            CarBody.SEDAN -> {
                shadow(-0.24f, -0.5f, 0.24f, 0.5f, 0.12f)
                wheels(0.24f, -0.37f..-0.2f, 0.2f..0.37f)
                shell(-0.24f, -0.5f, 0.24f, 0.5f, 0.12f, body)
                decalBelowGlass(look)
                gloss(-0.06f, -0.36f, 0.13f, 0.09f, 0.45f)
                glass(-0.19f to -0.2f, 0.19f to -0.2f, 0.16f to -0.06f, -0.16f to -0.06f)
                roof(-0.17f, -0.06f, 0.17f, 0.2f, body, 0.05f)
                glass(-0.16f to 0.2f, 0.16f to 0.2f, 0.18f to 0.3f, -0.18f to 0.3f)
                lights(0.15f, -0.46f, 0.49f)
                roofCenter = 0.07f
            }
            CarBody.SPORT -> {
                shadow(-0.23f, -0.48f, 0.23f, 0.5f, 0.14f)
                wheels(0.23f, -0.36f..-0.2f, 0.2f..0.38f)
                shell(-0.23f, -0.42f, 0.23f, 0.5f, 0.14f, body)
                poly(paintBrush(body, 0.21f), -0.21f to -0.4f, -0.1f to -0.52f, 0.1f to -0.52f, 0.21f to -0.4f)
                decalBelowGlass(look)
                gloss(-0.06f, -0.34f, 0.12f, 0.08f, 0.5f)
                rect(-0.25f, 0.42f, -0.19f, 0.5f, look.accent, 0.01f)
                rect(0.19f, 0.42f, 0.25f, 0.5f, look.accent, 0.01f)
                glass(-0.17f to -0.16f, 0.17f to -0.16f, 0.13f to -0.02f, -0.13f to -0.02f)
                roof(-0.13f, -0.02f, 0.13f, 0.14f, body, 0.05f)
                glass(-0.13f to 0.14f, 0.13f to 0.14f, 0.15f to 0.22f, -0.15f to 0.22f)
                rect(-0.26f, 0.44f, 0.26f, 0.5f, chromeBrushV(0.44f, 0.5f), 0.02f)
                lights(0.12f, -0.45f, 0.47f)
                roofCenter = 0.06f
            }
            CarBody.BUGGY -> {
                shadow(-0.2f, -0.4f, 0.2f, 0.42f, 0.1f)
                wheels(0.2f, -0.43f..-0.17f, 0.14f..0.43f, out = 0.1f, depth = 0.13f)
                shell(-0.2f, -0.4f, 0.2f, 0.42f, 0.1f, body)
                decalBelowGlass(look)
                gloss(-0.05f, -0.28f, 0.1f, 0.07f, 0.45f)
                circle(0f, 0.08f, 0.08f, Tire)
                circle(0f, 0.08f, 0.035f, Metal.ChromeMid)
                scope.drawRoundRect(
                    chromeBrushH(-0.16f, 0.16f), o(-0.16f, -0.08f), Size(0.32f * l, 0.34f * l), CornerRadius(0.04f * l),
                    alpha = a, style = Stroke(0.03f * l),
                )
                rect(-0.14f, -0.36f, 0.14f, -0.3f, shade, 0.02f)
                lights(0.12f, -0.37f, 0.41f)
                roofCenter = -0.18f
            }
            CarBody.PICKUP -> {
                shadow(-0.24f, -0.5f, 0.24f, 0.5f, 0.1f)
                wheels(0.24f, -0.38f..-0.21f, 0.22f..0.39f)
                shell(-0.24f, -0.5f, 0.24f, 0.5f, 0.1f, body)
                decalBelowGlass(look)
                gloss(-0.06f, -0.4f, 0.13f, 0.07f, 0.45f)
                glass(-0.19f to -0.27f, 0.19f to -0.27f, 0.17f to -0.15f, -0.17f to -0.15f)
                roof(-0.18f, -0.15f, 0.18f, 0.05f, body, 0.04f)
                // Caçamba com assoalho de chapa metálica (frisos).
                rect(-0.2f, 0.1f, 0.2f, 0.47f, Brush.verticalGradient(listOf(lerp(shade, Color.Black, 0.25f), shade), startY = o(0f, 0.1f).y, endY = o(0f, 0.47f).y), 0.03f)
                for (x in listOf(-0.12f, -0.04f, 0.04f, 0.12f)) rect(x - 0.012f, 0.13f, x + 0.012f, 0.44f, Metal.ChromeDark.copy(alpha = 0.7f), 0.006f)
                strokeRect(-0.2f, 0.1f, 0.2f, 0.47f, Metal.ChromeMid, 0.015f, 0.03f)
                lights(0.15f, -0.46f, 0.49f)
                roofCenter = -0.05f
            }
            CarBody.VAN -> {
                shadow(-0.25f, -0.5f, 0.25f, 0.5f, 0.08f)
                wheels(0.25f, -0.38f..-0.22f, 0.24f..0.4f)
                shell(-0.25f, -0.5f, 0.25f, 0.5f, 0.08f, body)
                decalBelowGlass(look)
                glass(-0.2f to -0.42f, 0.2f to -0.42f, 0.19f to -0.31f, -0.19f to -0.31f)
                roof(-0.21f, -0.3f, 0.21f, 0.46f, body, 0.04f)
                for (y in listOf(-0.15f, 0.05f, 0.25f)) rect(-0.18f, y, 0.18f, y + 0.02f, shade)
                lights(0.17f, -0.47f, 0.49f)
                roofCenter = 0.15f
            }
            CarBody.FORMULA -> {
                shadow(-0.14f, -0.49f, 0.14f, 0.42f, 0.06f)
                wheels(0.3f, -0.4f..-0.22f, 0.18f..0.4f, out = 0f, depth = 0.12f)
                rect(-0.28f, -0.5f, 0.28f, -0.45f, Metal.paint(look.accent), 0.015f)
                poly(paintBrush(body, 0.14f), 0f to -0.49f, 0.08f to -0.2f, 0.14f to 0.1f, 0.1f to 0.42f, -0.1f to 0.42f, -0.14f to 0.1f, -0.08f to -0.2f)
                decalBelowGlass(look)
                gloss(-0.03f, -0.25f, 0.05f, 0.12f, 0.5f)
                rect(-0.25f, 0.41f, 0.25f, 0.5f, Metal.paint(look.accent), 0.015f)
                circle(0f, 0f, 0.075f, Glass)
                circle(0f, 0.01f, 0.05f, look.accent)
                gloss(-0.02f, -0.01f, 0.03f, 0.03f, 0.7f)
                roofCenter = 0.22f
            }
        }
        decalOnRoof(look, roofCenter, measurer)
        if (locked) {
            circle(0.17f, 0.36f, 0.11f, Color.White)
            rect(0.12f, 0.35f, 0.22f, 0.43f, Color(0xFF37474F), 0.015f)
            scope.drawArc(Color(0xFF37474F), 180f, 180f, false, o(0.135f, 0.29f), Size(0.07f * l, 0.1f * l), alpha = a, style = Stroke(0.018f * l))
        }
    }

    fun lights(x: Float, front: Float, rear: Float) {
        for (s in listOf(-1f, 1f)) {
            circle(s * x, front, 0.04f, Metal.ChromeMid)
            circle(s * x, front, 0.03f, Headlight)
            circle(s * x - 0.008f, front - 0.008f, 0.012f, Color.White)
        }
        rect(-x - 0.05f, rear - 0.025f, -x + 0.03f, rear, Taillight, 0.01f)
        rect(x - 0.03f, rear - 0.025f, x + 0.05f, rear, Taillight, 0.01f)
    }

    fun decalBelowGlass(look: CarLook) {
        when (look.decal) {
            CarDecal.STRIPES -> {
                rect(-0.075f, -0.5f, -0.03f, 0.5f, look.accent)
                rect(0.03f, -0.5f, 0.075f, 0.5f, look.accent)
            }
            CarDecal.FLAMES -> {
                val flame = Color(0xFFFFB300)
                for (s in listOf(-1f, 1f)) {
                    poly(look.accent, s * 0.2f to -0.46f, s * 0.05f to -0.47f, s * 0.12f to -0.38f, s * 0.04f to -0.36f, s * 0.13f to -0.28f, s * 0.2f to -0.3f)
                    poly(flame, s * 0.18f to -0.44f, s * 0.09f to -0.44f, s * 0.13f to -0.39f, s * 0.09f to -0.37f, s * 0.15f to -0.32f, s * 0.18f to -0.33f)
                }
            }
            else -> Unit
        }
    }

    fun decalOnRoof(look: CarLook, y: Float, measurer: TextMeasurer?) {
        when (look.decal) {
            CarDecal.NUMBER -> {
                circle(0f, y, 0.1f, look.accent)
                if (measurer != null && l > 24f) {
                    val text = look.number.toString()
                    val style = TextStyle(color = Color(0xFF1C1D2B), fontWeight = FontWeight.Black, fontSize = with(scope) { (l * 0.12f).toSp() })
                    val layout = measurer.measure(text, style)
                    scope.drawText(layout, topLeft = o(0f, y) - Offset(layout.size.width / 2f, layout.size.height / 2f), alpha = a)
                }
            }
            CarDecal.CHECKERED -> {
                val s = 0.05f
                for (i in 0 until 4) for (j in 0 until 3) {
                    val color = if ((i + j) % 2 == 0) Color.White else Color(0xFF1C1D2B)
                    rect(-0.1f + i * s, y - 0.075f + j * s, -0.1f + (i + 1) * s, y - 0.075f + (j + 1) * s, color)
                }
            }
            else -> Unit
        }
    }
}

/** Carrinho isolado, para telas e botões. */
@Composable
fun CarIcon(
    look: CarLook,
    modifier: Modifier = Modifier,
    rotation: Float = 0f,
    description: String? = null,
) {
    val measurer = rememberTextMeasurer()
    val semantic = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    Canvas(modifier.then(semantic)) {
        drawCar(Offset(size.width / 2, size.height / 2), minOf(size.width, size.height) * 0.92f, look, rotation, textMeasurer = measurer)
    }
}
