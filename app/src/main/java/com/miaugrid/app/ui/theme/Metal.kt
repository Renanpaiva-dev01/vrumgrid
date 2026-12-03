package com.miaugrid.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.miaugrid.app.ui.graphics.GraphicsCache

/**
 * Acabamentos metálicos do VrumGrid: cromado, grafite (gunmetal) e pintura metálica
 * colorida, com textura de metal escovado, brilho diagonal e chanfro nas bordas.
 */
object Metal {
    val ChromeLight = Color(0xFFF7F9FC)
    val ChromeMid = Color(0xFFB9C0CB)
    val ChromeDark = Color(0xFF6F7885)
    val GunmetalLight = Color(0xFF5C6371)
    val Gunmetal = Color(0xFF32373F)
    val GunmetalDeep = Color(0xFF1B1E24)

    /** Cromado: faixas claras e escuras como um reflexo do céu e do chão. */
    val chromeColors = listOf(ChromeLight, ChromeMid, ChromeDark, Color(0xFFE6EAEF), ChromeMid)

    fun chrome(): Brush = Brush.verticalGradient(chromeColors)

    fun gunmetal(): Brush = Brush.verticalGradient(listOf(GunmetalLight, Gunmetal, GunmetalDeep, Color(0xFF3C424D)))

    /** Pintura metálica: topo mais claro, faixa escura no meio, reflexo embaixo. */
    fun paintColors(base: Color): List<Color> = listOf(
        lerp(base, Color.White, 0.42f),
        lerp(base, Color.White, 0.12f),
        base,
        lerp(base, Color.Black, 0.28f),
        lerp(base, Color.White, 0.08f),
    )

    fun paint(base: Color): Brush = Brush.verticalGradient(paintColors(base))

    /** Textura de metal escovado repetida (a imagem é gerada uma vez e reaproveitada). */
    fun brushedTexture(): Brush =
        ShaderBrush(ImageShader(GraphicsCache.brushedMetal(), TileMode.Repeated, TileMode.Repeated))
}

/**
 * Superfície metálica: fundo ([base] em pintura metálica, ou grafite quando nulo), textura
 * escovada, brilho diagonal e chanfro (borda clara em cima, escura embaixo).
 */
fun Modifier.metalSurface(shape: Shape, base: Color? = null, bevel: Dp = 1.5.dp, chrome: Boolean = false): Modifier = this
    .clip(shape)
    .background(
        when {
            chrome -> Metal.chrome()
            base != null -> Metal.paint(base)
            else -> Metal.gunmetal()
        },
        shape,
    )
    .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val texture = Metal.brushedTexture()
        val sheen = Brush.linearGradient(
            0f to Color.Transparent,
            0.42f to Color.Transparent,
            0.5f to Color.White.copy(alpha = 0.22f),
            0.58f to Color.Transparent,
            1f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width, size.height * 1.4f),
        )
        val edge = Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.45f)),
            start = Offset.Zero,
            end = Offset(0f, size.height),
        )
        val stroke = Stroke(bevel.toPx())
        onDrawWithContent {
            drawOutline(outline, texture, alpha = if (chrome) 0.35f else 0.55f)
            drawOutline(outline, sheen)
            drawContent()
            if (bevel.value > 0f) drawOutline(outline, edge, style = stroke)
        }
    }
