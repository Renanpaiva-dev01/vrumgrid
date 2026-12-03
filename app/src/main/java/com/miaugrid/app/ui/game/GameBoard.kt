package com.miaugrid.app.ui.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.miaugrid.app.ui.components.CarLook
import com.miaugrid.app.ui.components.drawCar
import com.miaugrid.app.ui.graphics.GraphicsCache
import com.miaugrid.app.ui.graphics.renderBitmap
import com.miaugrid.app.ui.theme.BoardColors
import com.miaugrid.app.ui.theme.LocalBoardColors
import com.miaugrid.app.ui.theme.Metal
import com.miaugrid.app.ui.theme.Road
import com.miaugrid.app.ui.theme.metalSurface
import com.miaugrid.core.game.DriftPlan
import com.miaugrid.core.game.TimedMark
import com.miaugrid.core.model.Position
import com.miaugrid.core.model.Puzzle
import com.miaugrid.core.model.PuzzleLayout
import com.miaugrid.core.settings.CarBody
import com.miaugrid.core.settings.UserSettings
import com.miaugrid.core.solver.BoardUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Tabuleiro como mapa de uma cidade em chapa metálica: cada região é um bairro (placa
 * anodizada colorida) separado por ruas, com moldura cromada.
 *
 * Desempenho: o fundo (bairros, ruas, parafusos) é desenhado uma vez numa imagem e
 * reaproveitado; os carros também são imagens pré-renderizadas. A cada quadro só entram as
 * partes que mudam (X, carros, drift).
 *
 * Gestos:
 * - toque simples: marca/desmarca X (ou aplica a ferramenta escolhida) **na hora**, sem
 *   esperar o intervalo de toque duplo;
 * - toque duplo: estaciona um carro (o ViewModel desfaz o X do primeiro toque);
 * - arrastar: marca (ou desmarca) várias células com X numa única jogada.
 *
 * Com a marcação automática ligada, o carrinho do jogador faz um drift em volta do carro
 * recém-estacionado ([drive]): marca as vizinhas, dispara a varredura da linha e da coluna
 * ao passar pelas vizinhas laterais, e por fim o bairro é marcado numa onda.
 */
@Composable
fun GameBoard(
    puzzle: Puzzle,
    cats: Set<Position>,
    marks: Set<Position>,
    fixedCats: Set<Position>,
    blocked: Set<Position>,
    selected: Position?,
    settings: UserSettings,
    feedback: Feedback?,
    pulse: PlacementPulse?,
    hint: HintDisplay?,
    drive: DriveAnimation?,
    driver: CarLook,
    enabled: Boolean,
    onTap: (Position) -> Unit,
    onDoubleTap: (Position) -> Unit,
    onDragMarks: (List<Position>, Boolean) -> Unit,
    onDriveFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBoardColors.current
    val n = puzzle.size
    val textMeasurer = rememberTextMeasurer()

    val currentCats by rememberUpdatedState(cats)
    val currentMarks by rememberUpdatedState(marks)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnDrag by rememberUpdatedState(onDragMarks)
    val currentOnDriveFinished by rememberUpdatedState(onDriveFinished)

    var dragCells by remember { mutableStateOf<List<Position>>(emptyList()) }
    var dragMarking by remember { mutableStateOf(true) }

    // Entrada do tabuleiro: cresce e aparece suavemente.
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(puzzle.id) { entrance.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 260f)) }

    // Carro estacionando: cai na vaga girando de leve.
    val pop = remember { Animatable(1f) }
    LaunchedEffect(pulse?.id) {
        if (pulse != null) {
            pop.snapTo(0f)
            pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 420f))
        }
    }

    // Erro: cone tremendo e brilho que some.
    val shake = remember { Animatable(0f) }
    val errorAlpha = remember { Animatable(0f) }
    LaunchedEffect(feedback?.id) {
        if (feedback != null) {
            errorAlpha.snapTo(1f)
            shake.snapTo(0f)
            shake.animateTo(0f, keyframes {
                durationMillis = 380
                -1f at 60; 1f at 120; -0.7f at 190; 0.7f at 260; -0.3f at 320
            })
            errorAlpha.animateTo(0f, tween(durationMillis = 1200, easing = LinearEasing))
        }
    }

    // Drift do carrinho (tempo em milissegundos desde o início).
    val driveClock = remember { Animatable(0f) }
    LaunchedEffect(drive?.id) {
        if (drive == null) return@LaunchedEffect
        driveClock.snapTo(0f)
        driveClock.animateTo(drive.plan.totalMillis.toFloat(), tween(drive.plan.totalMillis, easing = LinearEasing))
        currentOnDriveFinished(drive.id)
    }
    val reveal: Map<Position, TimedMark> = remember(drive?.id) { drive?.plan?.marks?.associateBy { it.position }.orEmpty() }

    val pulseGlow by rememberInfiniteTransition(label = "glow").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "hintGlow",
    )

    fun cellAt(offset: Offset, size: IntSize): Position? {
        if (size.width == 0) return null
        val cell = size.width.toFloat() / n
        val col = floor(offset.x / cell).toInt()
        val row = floor(offset.y / cell).toInt()
        return if (row in 0 until n && col in 0 until n) Position(row, col) else null
    }

    val description = "Tabuleiro $n por $n, ${cats.size} de $n carros estacionados, ${marks.size} marcações."

    // Moldura cromada em volta do mapa.
    Box(
        modifier
            .aspectRatio(1f)
            .graphicsLayer {
                val s = 0.92f + 0.08f * entrance.value
                scaleX = s
                scaleY = s
                alpha = entrance.value.coerceIn(0f, 1f)
            }
            .metalSurface(RoundedCornerShape(22.dp), chrome = true, bevel = 2.dp)
            .padding(7.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .testTag("board")
                .semantics { contentDescription = description }
                .pointerInput(n) {
                    // Toque imediato; o toque duplo é reconhecido pelo segundo toque na mesma casa.
                    var lastCell: Position? = null
                    var lastUp = 0L
                    awaitEachGesture {
                        awaitFirstDown()
                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        if (!currentEnabled) return@awaitEachGesture
                        val cell = cellAt(up.position, size) ?: return@awaitEachGesture
                        up.consume()
                        val double = cell == lastCell && up.uptimeMillis - lastUp <= viewConfiguration.doubleTapTimeoutMillis
                        if (double) {
                            lastCell = null
                            currentOnDoubleTap(cell)
                        } else {
                            lastCell = cell
                            lastUp = up.uptimeMillis
                            currentOnTap(cell)
                        }
                    }
                }
                .pointerInput(n) {
                    detectDragGestures(
                        onDragStart = { o ->
                            val start = cellAt(o, size)
                            if (!currentEnabled || start == null) {
                                dragCells = emptyList()
                            } else {
                                dragMarking = start !in currentMarks
                                dragCells = if (start in currentCats) emptyList() else listOf(start)
                            }
                        },
                        onDrag = { change, _ ->
                            if (currentEnabled) {
                                change.consume()
                                val cell = cellAt(change.position, size)
                                if (cell != null && cell !in dragCells && cell !in currentCats) dragCells = dragCells + cell
                            }
                        },
                        onDragEnd = {
                            val cells = dragCells
                            dragCells = emptyList()
                            if (currentEnabled && cells.isNotEmpty()) currentOnDrag(cells, dragMarking)
                        },
                        onDragCancel = { dragCells = emptyList() },
                    )
                },
        ) {
            val cell = size.width / n
            val gap = cell * 0.09f
            val radius = cell * 0.2f
            val layout = puzzle.layout

            // 1. Fundo pré-renderizado (bairros metálicos, ruas, faixas, parafusos).
            drawImage(boardBackground(puzzle, size.width.toInt(), colors, settings.colorBlindAssist, this, textMeasurer))

            // 2. Destaque de linha e coluna selecionadas
            if (selected != null && settings.highlightLines) {
                val tint = Color.White.copy(alpha = 0.2f)
                drawRect(tint, Offset(0f, selected.row * cell), Size(size.width, cell))
                drawRect(tint, Offset(selected.col * cell, 0f), Size(cell, size.height))
            }

            // 3. Dica
            if (hint != null) {
                for (unit in hint.units) for (p in unitCells(unit, puzzle)) {
                    drawRoundRect(colors.hint.copy(alpha = 0.3f * pulseGlow), Offset(p.col * cell + gap / 2, p.row * cell + gap / 2), Size(cell - gap, cell - gap), CornerRadius(radius))
                }
                val dash = PathEffect.dashPathEffect(floatArrayOf(cell * 0.12f, cell * 0.08f))
                for (p in hint.cells) {
                    drawRoundRect(
                        colors.hint.copy(alpha = pulseGlow), Offset(p.col * cell + cell * 0.1f, p.row * cell + cell * 0.1f),
                        Size(cell * 0.8f, cell * 0.8f), CornerRadius(radius), style = Stroke(width = cell * 0.07f, pathEffect = dash),
                    )
                }
                hint.focus?.let { p ->
                    drawCircle(colors.hint.copy(alpha = pulseGlow), radius = cell * 0.46f, center = center(p, cell), style = Stroke(cell * 0.08f))
                }
            }

            // 4. Seleção
            if (selected != null) {
                drawRoundRect(
                    colors.selection, Offset(selected.col * cell + gap / 2, selected.row * cell + gap / 2),
                    Size(cell - gap, cell - gap), CornerRadius(radius), style = Stroke(cell * 0.07f),
                )
            }

            // 5. Drift: marcas de pneu e varreduras de linha/coluna
            val t = driveClock.value
            val plan = drive?.plan
            val driving = plan != null && t < plan.totalMillis
            if (driving) {
                drawSkidMarks(plan, t, cell, size.width, colors)
                drawSweeps(plan, t, cell)
            }

            // 6. Pontos de bloqueio confirmados pelo motor e X (do jogador ou do carrinho)
            val dragSet = dragCells.toSet()
            for (r in 0 until n) for (c in 0 until n) {
                val p = Position(r, c)
                if (p in cats) continue
                val marked = if (p in dragSet) dragMarking else p in marks
                val timed = if (driving) reveal[p] else null
                val at = timed?.atMillis?.toFloat()
                when {
                    marked && (at == null || t >= at) -> {
                        val since = if (at != null) t - at else Float.MAX_VALUE
                        val grow = (since / 220f).coerceIn(0f, 1f)
                        val s = 1.5f - 0.5f * grow
                        val cc = center(p, cell)
                        if (since < 320f) {
                            // Faísca quando o X aparece.
                            val k = since / 320f
                            drawCircle(Road.TaxiYellow.copy(alpha = 0.55f * (1 - k)), radius = cell * (0.2f + 0.3f * k), center = cc, style = Stroke(cell * 0.05f))
                        }
                        drawX(cc, cell * 0.2f * s, colors.markX.copy(alpha = if (p in dragSet) 0.55f else 0.9f), cell * 0.085f)
                    }
                    marked -> Unit
                    settings.showBlockedCells && p in blocked -> drawCircle(colors.blockedDot, radius = cell * 0.06f, center = center(p, cell))
                }
            }

            // 7. Carros estacionados
            for (p in cats) {
                val fixed = p in fixedCats
                val region = layout.regionAt(p)
                // Carros do jogador usam o modelo e o adesivo da garagem, na cor do bairro (a cor
                // continua dizendo de qual bairro é o carro). Fixos: van cinza com cadeado.
                val look = if (fixed) {
                    CarLook(body = CarBody.VAN, color = colors.fixedCar, accent = Color.White)
                } else {
                    driver.copy(color = colors.parkedCars[region % colors.parkedCars.size])
                }
                val anim = if (pulse?.position == p) pop.value else 1f
                scale(1f + 0.5f * (1f - anim), center(p, cell)) {
                    drawCar(center(p, cell), cell * 0.82f, look, rotation = -24f * (1f - anim), alpha = anim.coerceIn(0.2f, 1f), textMeasurer = textMeasurer, locked = fixed)
                }
            }

            // 8. Carrinho do jogador no drift, com fumaça dos pneus
            if (driving) drawDriftingCar(plan, t, cell, size.width, driver, textMeasurer)

            // 9. Erro: cone tremendo na célula recusada e anel nos carros em conflito
            if (feedback != null && errorAlpha.value > 0f) {
                val a = errorAlpha.value
                val c0 = center(feedback.position, cell) + Offset(shake.value * cell * 0.12f, 0f)
                drawCircle(colors.error.copy(alpha = 0.25f * a), radius = cell * 0.42f, center = c0)
                drawCone(c0, cell * 0.62f, a)
                for (p in feedback.conflicts) {
                    drawCircle(
                        colors.error.copy(alpha = a), radius = cell * 0.47f, center = center(p, cell),
                        style = Stroke(cell * 0.08f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(cell * 0.15f, cell * 0.08f))),
                    )
                }
            }
        }
    }
}

private fun center(p: Position, cell: Float) = Offset(p.col * cell + cell / 2, p.row * cell + cell / 2)

private fun smoothstep(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3 - 2 * c)
}

// ------------------------------------------------------------------ fundo pré-renderizado

private data class BoardKey(val id: String, val regions: Int, val px: Int, val colors: BoardColors, val colorBlind: Boolean, val density: Float)

/** Fundo do tabuleiro, desenhado uma vez por fase e tamanho (a tela de carregamento já prepara o primeiro). */
fun boardBackground(puzzle: Puzzle, px: Int, colors: BoardColors, colorBlind: Boolean, density: Density, measurer: TextMeasurer?): ImageBitmap {
    val key = BoardKey(puzzle.id, puzzle.layout.hashCode(), px, colors, colorBlind, density.density)
    return GraphicsCache.boards.getOrPut(key) {
        renderBitmap(px, px, density) { drawBoardBase(puzzle.layout, colors, colorBlind, measurer) }
    }
}

private fun DrawScope.drawBoardBase(layout: PuzzleLayout, colors: BoardColors, colorBlind: Boolean, measurer: TextMeasurer?) {
    val n = layout.size
    val cell = size.width / n
    val gap = cell * 0.09f
    val radius = cell * 0.2f

    // 1. Ruas: asfalto escuro com leve brilho metálico.
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(colors.street, Color.White, 0.08f), colors.street, lerp(colors.street, Color.Black, 0.3f))),
        cornerRadius = CornerRadius(cell * 0.3f),
    )

    // 2. Bairros: placas anodizadas. O degradê é no espaço do tabuleiro (faixas diagonais
    // de reflexo), então células do mesmo bairro emendam sem costura.
    val brushes = colors.regions.map { base ->
        Brush.linearGradient(
            listOf(lerp(base, Color.White, 0.38f), base, lerp(base, Color.Black, 0.16f), base, lerp(base, Color.White, 0.22f)),
            start = Offset.Zero,
            end = Offset(size.width * 0.75f, size.height * 0.75f),
            tileMode = TileMode.Mirror,
        )
    }
    for (r in 0 until n) for (c in 0 until n) {
        val region = layout.regionAt(r, c)
        val brush = brushes[region % brushes.size]
        val x0 = c * cell + gap / 2
        val y0 = r * cell + gap / 2
        drawRoundRect(brush, Offset(x0, y0), Size(cell - gap, cell - gap), CornerRadius(radius))
        if (c + 1 < n && layout.regionAt(r, c + 1) == region) {
            drawRect(brush, Offset((c + 1) * cell - gap / 2 - radius, y0), Size(gap + 2 * radius, cell - gap))
        }
        if (r + 1 < n && layout.regionAt(r + 1, c) == region) {
            drawRect(brush, Offset(x0, (r + 1) * cell - gap / 2 - radius), Size(cell - gap, gap + 2 * radius))
        }
        if (c + 1 < n && r + 1 < n && layout.regionAt(r, c + 1) == region &&
            layout.regionAt(r + 1, c) == region && layout.regionAt(r + 1, c + 1) == region
        ) {
            drawRect(brush, Offset((c + 1) * cell - gap / 2 - radius, (r + 1) * cell - gap / 2 - radius), Size(gap + 2 * radius, gap + 2 * radius))
        }
        if (colorBlind) drawPattern(region, Offset(x0, y0), cell - gap, colors)
    }

    // 3. Textura de metal escovado sobre tudo.
    drawRect(Metal.brushedTexture(), alpha = 0.2f)

    // 4. Chanfro das placas: borda clara em cima/esquerda e sombra embaixo/direita,
    // só onde o bairro termina (dá relevo de chapa estampada).
    val edge = gap * 0.32f
    val light = Color.White.copy(alpha = 0.55f)
    val dark = Color.Black.copy(alpha = 0.32f)
    for (r in 0 until n) for (c in 0 until n) {
        val region = layout.regionAt(r, c)
        val x0 = c * cell + gap / 2
        val y0 = r * cell + gap / 2
        val x1 = (c + 1) * cell - gap / 2
        val y1 = (r + 1) * cell - gap / 2
        val topOpen = r == 0 || layout.regionAt(r - 1, c) != region
        val bottomOpen = r == n - 1 || layout.regionAt(r + 1, c) != region
        val leftOpen = c == 0 || layout.regionAt(r, c - 1) != region
        val rightOpen = c == n - 1 || layout.regionAt(r, c + 1) != region
        val inset = radius * 0.8f
        if (topOpen) drawLine(light, Offset(x0 + (if (leftOpen) inset else 0f), y0 + edge / 2), Offset(x1 - (if (rightOpen) inset else 0f), y0 + edge / 2), edge)
        if (leftOpen) drawLine(light.copy(alpha = 0.35f), Offset(x0 + edge / 2, y0 + (if (topOpen) inset else 0f)), Offset(x0 + edge / 2, y1 - (if (bottomOpen) inset else 0f)), edge)
        if (bottomOpen) drawLine(dark, Offset(x0 + (if (leftOpen) inset else 0f), y1 - edge / 2), Offset(x1 - (if (rightOpen) inset else 0f), y1 - edge / 2), edge)
        if (rightOpen) drawLine(dark.copy(alpha = 0.22f), Offset(x1 - edge / 2, y0 + (if (topOpen) inset else 0f)), Offset(x1 - edge / 2, y1 - (if (bottomOpen) inset else 0f)), edge)
    }

    // 5. Faixa tracejada no meio das ruas entre bairros diferentes
    val lane = PathEffect.dashPathEffect(floatArrayOf(cell * 0.12f, cell * 0.1f))
    for (r in 0 until n) for (c in 0 until n) {
        val region = layout.regionAt(r, c)
        if (c + 1 < n && layout.regionAt(r, c + 1) != region) {
            drawLine(colors.streetPaint, Offset((c + 1) * cell, r * cell + gap), Offset((c + 1) * cell, (r + 1) * cell - gap), gap * 0.18f, pathEffect = lane)
        }
        if (r + 1 < n && layout.regionAt(r + 1, c) != region) {
            drawLine(colors.streetPaint, Offset(c * cell + gap, (r + 1) * cell), Offset((c + 1) * cell - gap, (r + 1) * cell), gap * 0.18f, pathEffect = lane)
        }
    }

    // 6. Parafusos cromados nos cruzamentos onde bairros diferentes se encontram.
    val rivet = gap * 0.42f
    for (r in 1 until n) for (c in 1 until n) {
        val ids = setOf(layout.regionAt(r - 1, c - 1), layout.regionAt(r - 1, c), layout.regionAt(r, c - 1), layout.regionAt(r, c))
        if (ids.size < 3) continue
        val p = Offset(c * cell, r * cell)
        drawCircle(Color.Black.copy(alpha = 0.35f), rivet, p + Offset(rivet * 0.2f, rivet * 0.25f))
        drawCircle(Brush.linearGradient(Metal.chromeColors, start = p - Offset(rivet, rivet), end = p + Offset(rivet, rivet)), rivet, p)
    }

    if (colorBlind && measurer != null) {
        val style = TextStyle(color = colors.patternInk.copy(alpha = 0.9f), fontSize = (cell * 0.2f).toSp(), fontWeight = FontWeight.Black)
        for (region in 0 until n) {
            val first = layout.regionCells[region].first()
            drawText(measurer, "${'A' + region}", topLeft = Offset(first.col * cell + gap + cell * 0.04f, first.row * cell + gap), style = style)
        }
    }
}

// ------------------------------------------------------------------ drift

/** Ângulo (graus, 0 = para cima, sentido horário) do carrinho em volta da vaga no instante [t]. */
private fun orbitDegrees(plan: DriftPlan, t: Float): Float = -22.5f + 360f * (t / plan.orbitMillis)

/** Fim da aparição do carrinho: completa a volta e sai um pouco além. */
private fun carExitMillis(plan: DriftPlan) = plan.orbitMillis * 1.1f

/** Posição do carrinho no drift: contorna as 8 vizinhas num "quadrado arredondado". */
private fun orbitPosition(plan: DriftPlan, t: Float, cell: Float, boardPx: Float): Offset {
    val rad = orbitDegrees(plan, t) * (PI.toFloat() / 180f)
    val s = sin(rad)
    val c = cos(rad)
    val square = 1f / max(abs(s), abs(c))
    val r = cell * (1f + 0.62f * (square - 1f))
    val p = center(plan.center, cell) + Offset(s * r, -c * r)
    val margin = cell * 0.42f
    return Offset(p.x.coerceIn(margin, boardPx - margin), p.y.coerceIn(margin, boardPx - margin))
}

/** Direção do nariz: tangente da curva mais o ângulo de derrapagem (o carro "aponta" para dentro). */
private fun driftHeading(plan: DriftPlan, t: Float): Float {
    val u = t / plan.orbitMillis
    val slip = 38f * smoothstep(u / 0.14f) * (1f - smoothstep((u - 0.92f) / 0.18f))
    return orbitDegrees(plan, t) + 90f + slip
}

private fun DrawScope.drawSkidMarks(plan: DriftPlan, t: Float, cell: Float, boardPx: Float, colors: BoardColors) {
    val end = minOf(t, carExitMillis(plan))
    if (end <= 0f) return
    val fade = 1f - smoothstep((t - plan.totalMillis * 0.7f) / (plan.totalMillis * 0.3f))
    for (side in listOf(-1f, 1f)) {
        val path = Path()
        var k = 0f
        var first = true
        val stepMs = plan.orbitMillis / 48f
        while (k <= end) {
            val pos = orbitPosition(plan, k, cell, boardPx)
            val h = driftHeading(plan, k) * (PI.toFloat() / 180f)
            val forward = Offset(sin(h), -cos(h))
            val sideways = Offset(cos(h), sin(h))
            val rear = pos - forward * (cell * 0.26f) + sideways * (side * cell * 0.16f)
            if (first) path.moveTo(rear.x, rear.y) else path.lineTo(rear.x, rear.y)
            first = false
            k += stepMs
        }
        drawPath(path, colors.trail, alpha = fade, style = Stroke(cell * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Varredura da linha ou coluna: um rastro de luz corre a partir da vizinha. */
private fun DrawScope.drawSweeps(plan: DriftPlan, t: Float, cell: Float) {
    for (sweep in plan.sweeps) {
        val d = (t - sweep.startMillis) / sweep.millisPerCell
        if (d <= 0f || d > sweep.cells + 4f) continue
        val reach = minOf(d, sweep.cells.toFloat())
        val fade = if (d <= sweep.cells) 1f else 1f - (d - sweep.cells) / 4f
        val dir = Offset(sweep.dCol.toFloat(), sweep.dRow.toFloat())
        val from = center(sweep.from, cell)
        val head = from + dir * (reach * cell)
        val tail = from + dir * (maxOf(0f, reach - 2.5f) * cell)
        drawLine(
            Brush.linearGradient(listOf(Road.TaxiYellow.copy(alpha = 0f), Road.TaxiYellow.copy(alpha = 0.85f * fade)), start = tail, end = head),
            tail, head, strokeWidth = cell * 0.2f, cap = StrokeCap.Round,
        )
        drawLine(Color.White.copy(alpha = 0.8f * fade), tail + (head - tail) * 0.5f, head, strokeWidth = cell * 0.06f, cap = StrokeCap.Round)
        if (d <= sweep.cells) drawCircle(Color.White.copy(alpha = 0.9f), radius = cell * 0.1f, center = head)
    }
}

private fun DrawScope.drawDriftingCar(plan: DriftPlan, t: Float, cell: Float, boardPx: Float, driver: CarLook, measurer: TextMeasurer) {
    val exit = carExitMillis(plan)
    if (t > exit) return
    val u = t / plan.orbitMillis
    val alpha = smoothstep(u / 0.06f) * (1f - smoothstep((t - plan.orbitMillis) / (exit - plan.orbitMillis)))
    // Fumaça dos pneus traseiros: bolinhas que crescem e somem atrás do carro.
    for (k in 1..7) {
        val tk = t - k * 42f
        if (tk < 0f) break
        val pos = orbitPosition(plan, tk, cell, boardPx)
        val h = driftHeading(plan, tk) * (PI.toFloat() / 180f)
        val rear = pos - Offset(sin(h), -cos(h)) * (cell * 0.32f)
        val life = k / 8f
        drawCircle(Color(0xFFE6E8EE), radius = cell * (0.1f + 0.22f * life), center = rear, alpha = 0.38f * (1f - life) * alpha)
    }
    val pos = orbitPosition(plan, t, cell, boardPx)
    drawCar(pos, cell * 0.8f, driver, rotation = driftHeading(plan, t), alpha = alpha, textMeasurer = measurer)
}

// ------------------------------------------------------------------ peças

private fun unitCells(unit: BoardUnit, puzzle: Puzzle): List<Position> = when (unit) {
    is BoardUnit.Row -> List(puzzle.size) { Position(unit.index, it) }
    is BoardUnit.Column -> List(puzzle.size) { Position(it, unit.index) }
    is BoardUnit.Region -> puzzle.layout.regionCells[unit.id]
}

private fun DrawScope.drawX(center: Offset, half: Float, color: Color, width: Float) {
    // Sombra leve dá relevo de tinta grossa sobre o metal.
    val shadow = Offset(width * 0.25f, width * 0.3f)
    val ink = Color.Black.copy(alpha = 0.18f * color.alpha)
    drawLine(ink, center + Offset(-half, -half) + shadow, center + Offset(half, half) + shadow, width, StrokeCap.Round)
    drawLine(ink, center + Offset(-half, half) + shadow, center + Offset(half, -half) + shadow, width, StrokeCap.Round)
    drawLine(color, center + Offset(-half, -half), center + Offset(half, half), width, StrokeCap.Round)
    drawLine(color, center + Offset(-half, half), center + Offset(half, -half), width, StrokeCap.Round)
}

/** Cone de trânsito: indica a vaga recusada. */
private fun DrawScope.drawCone(center: Offset, height: Float, alpha: Float) {
    val h = height
    val base = Path().apply {
        moveTo(center.x - h * 0.42f, center.y + h * 0.42f)
        lineTo(center.x + h * 0.42f, center.y + h * 0.42f)
        lineTo(center.x + h * 0.34f, center.y + h * 0.32f)
        lineTo(center.x - h * 0.34f, center.y + h * 0.32f)
        close()
    }
    val body = Path().apply {
        moveTo(center.x - h * 0.28f, center.y + h * 0.34f)
        lineTo(center.x + h * 0.28f, center.y + h * 0.34f)
        lineTo(center.x + h * 0.06f, center.y - h * 0.48f)
        lineTo(center.x - h * 0.06f, center.y - h * 0.48f)
        close()
    }
    drawPath(base, Road.Cone, alpha = alpha)
    drawPath(body, Road.Cone, alpha = alpha)
    drawLine(Color.White, Offset(center.x - h * 0.18f, center.y), Offset(center.x + h * 0.18f, center.y), h * 0.1f, alpha = alpha)
    drawLine(Color.White, Offset(center.x - h * 0.11f, center.y - h * 0.24f), Offset(center.x + h * 0.11f, center.y - h * 0.24f), h * 0.08f, alpha = alpha)
}

/** Padrões por bairro para o modo de cores acessível. */
private fun DrawScope.drawPattern(region: Int, topLeft: Offset, side: Float, colors: BoardColors) {
    val ink = colors.patternInk
    val w = (side * 0.03f).coerceAtLeast(1f)
    clipRect(topLeft.x, topLeft.y, topLeft.x + side, topLeft.y + side) {
        val step = side / 4
        when (region % 6) {
            0 -> for (k in -4..4) drawLine(ink, topLeft + Offset(k * step, 0f), topLeft + Offset(k * step + side, side), w)
            1 -> for (i in 1..3) for (j in 1..3) drawCircle(ink, radius = w * 1.4f, center = topLeft + Offset(i * step, j * step))
            2 -> for (i in 1..3) drawLine(ink, topLeft + Offset(0f, i * step), topLeft + Offset(side, i * step), w)
            3 -> for (i in 1..3) drawLine(ink, topLeft + Offset(i * step, 0f), topLeft + Offset(i * step, side), w)
            4 -> for (k in -4..4) drawLine(ink, topLeft + Offset(k * step + side, 0f), topLeft + Offset(k * step, side), w)
            else -> {
                for (i in 1..3) drawLine(ink, topLeft + Offset(0f, i * step), topLeft + Offset(side, i * step), w)
                for (i in 1..3) drawLine(ink, topLeft + Offset(i * step, 0f), topLeft + Offset(i * step, side), w)
            }
        }
    }
}
