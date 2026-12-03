package com.miaugrid.app.ui.graphics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.random.Random

/** Desenha [block] numa imagem fora da tela, uma única vez; depois a imagem é só copiada. */
fun renderBitmap(width: Int, height: Int, density: Density, block: DrawScope.() -> Unit): ImageBitmap {
    val bitmap = ImageBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap), Size(bitmap.width.toFloat(), bitmap.height.toFloat()), block)
    return bitmap
}

/** Cache LRU pequeno e seguro entre threads (a tela de carregamento pré-renderiza em segundo plano). */
class BitmapLru<K : Any>(private val capacity: Int) {
    private val map = object : LinkedHashMap<K, ImageBitmap>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, ImageBitmap>?) = size > capacity
    }

    @Synchronized
    fun getOrPut(key: K, create: () -> ImageBitmap): ImageBitmap = map[key] ?: create().also { map[key] = it }

    @Synchronized
    fun contains(key: K): Boolean = map.containsKey(key)

    @Synchronized
    fun clear() = map.clear()
}

/**
 * Gráficos pré-renderizados do jogo. Texturas, carros e o fundo do tabuleiro são desenhados
 * uma vez em imagens e depois apenas copiados a cada quadro, o que deixa as animações leves.
 * A tela de carregamento aquece este cache antes do primeiro uso.
 */
object GraphicsCache {

    private const val TEXTURE_SIZE = 256

    @Volatile
    private var brushed: ImageBitmap? = null

    /** Textura de metal escovado: riscos horizontais claros e escuros sobre fundo transparente. */
    fun brushedMetal(): ImageBitmap = brushed ?: synchronized(this) {
        brushed ?: renderBitmap(TEXTURE_SIZE, TEXTURE_SIZE, Density(1f)) {
            val rnd = Random(0xB0B)
            repeat(900) {
                val y = rnd.nextFloat() * TEXTURE_SIZE
                val x = rnd.nextFloat() * TEXTURE_SIZE
                val len = TEXTURE_SIZE * (0.15f + rnd.nextFloat() * 0.6f)
                val light = rnd.nextBoolean()
                val color = if (light) Color.White else Color.Black
                val alpha = 0.05f + rnd.nextFloat() * 0.18f
                val w = 0.6f + rnd.nextFloat() * 0.9f
                // Repete do outro lado para a textura emendar sem costura.
                for (dx in listOf(-TEXTURE_SIZE.toFloat(), 0f)) {
                    drawLine(color, Offset(x + dx, y), Offset(x + dx + len, y), w, alpha = alpha)
                }
            }
        }.also { brushed = it }
    }

    /** Carros já desenhados, por aparência e tamanho em pixels. */
    val cars = BitmapLru<Any>(160)

    /** Fundo do tabuleiro (bairros, ruas e moldura), por fase e tamanho. */
    val boards = BitmapLru<Any>(6)

    fun sizeFor(length: Float): Int = ceil(length * 1.18f).toInt().coerceAtLeast(2)
}
