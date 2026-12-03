package com.miaugrid.app.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.miaugrid.app.MiauGridApp
import com.miaugrid.app.ui.components.CarLook
import com.miaugrid.app.ui.components.LocalCarLook
import com.miaugrid.app.ui.components.carSprite
import com.miaugrid.app.ui.components.drawCar
import com.miaugrid.app.ui.game.boardBackground
import com.miaugrid.app.ui.graphics.GraphicsCache
import com.miaugrid.app.ui.theme.LocalBoardColors
import com.miaugrid.app.ui.theme.Metal
import com.miaugrid.app.ui.theme.Road
import com.miaugrid.app.ui.theme.metalSurface
import com.miaugrid.core.settings.CarBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Tela de carregamento. Enquanto o carrinho percorre a barra de progresso, prepara tudo o
 * que dá para deixar pronto antes do jogo:
 * 1. dados do jogador (progresso, configurações);
 * 2. a fase atual e a seguinte (geradas em segundo plano, sempre com solução única);
 * 3. a textura de metal escovado;
 * 4. os carros pré-renderizados em todas as cores do tabuleiro e o fundo do tabuleiro da
 *    fase atual, no tamanho da tela.
 *
 * Assim a primeira partida já abre sem engasgos.
 */
@Composable
fun LoadingScreen(onFinished: () -> Unit) {
    val finish by rememberUpdatedState(onFinished)
    val container = (LocalContext.current.applicationContext as MiauGridApp).container
    val look = LocalCarLook.current
    val boardColors = LocalBoardColors.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val progress = remember { Animatable(0f) }
    val title = remember { Animatable(0f) }
    var step by remember { mutableStateOf("Ligando o motor…") }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Metal.Gunmetal, Road.AsphaltDeep, Color(0xFF0E0F16))))
            .testTag("splash")
            .semantics(mergeDescendants = true) { contentDescription = "VrumGrid, carregando" },
    ) {
        // Largura estimada do tabuleiro na tela da partida (mesmas margens do GameScreen).
        val boardWidth: Dp = (minOf(maxWidth - 24.dp, 560.dp) - 14.dp).coerceAtLeast(120.dp)

        LaunchedEffect(Unit) {
            launch { title.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 200f)) }
            val started = System.currentTimeMillis()
            fun advance(to: Float, label: String) {
                step = label
                launch { progress.animateTo(to, tween(380, easing = FastOutSlowInEasing)) }
            }

            // 1. Dados do jogador
            container.playerData.loaded.first { it }
            advance(0.2f, "Abrindo a garagem…")

            // 2. Fase atual e a próxima (geradas fora da thread principal)
            val seed = container.endlessSeed()
            val level = container.playerData.progress.value.endlessLevel.coerceAtLeast(1)
            container.endless.prefetch(seed, level + 1)
            advance(0.35f, "Desenhando as ruas da cidade…")
            val puzzle = runCatching { container.endless.puzzle(seed, level) }.getOrNull()
            advance(0.55f, "Polindo a lataria…")

            // 3. Textura metálica
            withContext(Dispatchers.Default) { GraphicsCache.brushedMetal() }
            advance(0.65f, "Calibrando os pneus…")
            yield()

            // 4. Carros e tabuleiro pré-renderizados no tamanho da tela
            val boardPx = with(density) { boardWidth.toPx() }.toInt()
            val n = puzzle?.size ?: 5
            val cell = boardPx.toFloat() / n
            boardColors.parkedCars.forEachIndexed { i, color ->
                carSprite(look.copy(color = color), Math.round(cell * 0.82f), locked = false, textMeasurer = measurer, density = density.density)
                if (i % 3 == 2) yield()
            }
            carSprite(CarLook(CarBody.VAN, boardColors.fixedCar, Color.White), Math.round(cell * 0.82f), locked = true, textMeasurer = measurer, density = density.density)
            carSprite(look, Math.round(cell * 0.8f), locked = false, textMeasurer = measurer, density = density.density)
            advance(0.85f, "Aquecendo o motor…")
            yield()
            if (puzzle != null) {
                boardBackground(puzzle, boardPx, boardColors, container.playerData.settings.value.colorBlindAssist, density, measurer)
            }
            advance(1f, "Pronto!")

            // Tempo mínimo para a animação não piscar.
            val elapsed = System.currentTimeMillis() - started
            delay((900L - elapsed).coerceAtLeast(300L))
            finish()
        }

        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "VrumGrid",
                style = MaterialTheme.typography.displayMedium.copy(
                    brush = Brush.verticalGradient(Metal.chromeColors),
                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 6f), 10f),
                ),
                modifier = Modifier.graphicsLayer {
                    alpha = title.value.coerceIn(0f, 1f)
                    translationY = (1f - title.value) * 40f
                },
            )
            Text("Um carro por linha, coluna e bairro", style = MaterialTheme.typography.bodyMedium, color = Road.TaxiYellow)
            Spacer(Modifier.height(36.dp))
            LoadingRoad(progress.value, look, Modifier.widthIn(max = 420.dp).fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text(step, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.testTag("loading_step"))
        }
    }
}

/** Barra de progresso como uma estrada com moldura cromada: o carrinho anda até a bandeira. */
@Composable
private fun LoadingRoad(progress: Float, look: CarLook, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val wobble by rememberInfiniteTransition(label = "idle").animateFloat(
        -1f, 1f, infiniteRepeatable(tween(140, easing = LinearEasing), RepeatMode.Reverse), label = "wobble",
    )
    Box(
        modifier
            .height(54.dp)
            .metalSurface(RoundedCornerShape(27.dp), chrome = true, bevel = 2.dp)
            .padding(5.dp),
    ) {
        Canvas(Modifier.fillMaxSize().background(Road.Asphalt, RoundedCornerShape(22.dp))) {
            val h = size.height
            val flag = h * 0.8f
            val travel = size.width - flag - h * 1.3f
            val carX = h * 0.65f + travel * progress
            // Faixa pintada só no trecho já percorrido.
            drawLine(
                Road.TaxiYellow, Offset(h * 0.3f, h / 2), Offset(carX, h / 2), h * 0.07f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(h * 0.35f, h * 0.25f)),
            )
            val sq = h / 4
            for (r in 0 until 4) for (c in 0 until 2) {
                drawRect(if ((r + c) % 2 == 0) Color.White else Color.Black, Offset(size.width - flag + c * sq - h * 0.1f, r * sq), Size(sq, sq))
            }
            drawCar(Offset(carX, h / 2 + wobble * h * 0.012f), h * 1.05f, look, rotation = 90f, textMeasurer = measurer)
        }
    }
}
