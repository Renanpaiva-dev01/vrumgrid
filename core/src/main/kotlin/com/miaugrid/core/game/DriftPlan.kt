package com.miaugrid.core.game

import com.miaugrid.core.model.Position

/** Por que um X apareceu durante a marcação automática. */
enum class MarkSource {
    /** Casa vizinha, marcada quando o carrinho passa por ela no drift. */
    DRIFT,
    /** Resto da linha, varrido quando o drift passa pela vizinha da esquerda ou da direita. */
    ROW,
    /** Resto da coluna, varrido quando o drift passa pela vizinha de cima ou de baixo. */
    COLUMN,
    /** Resto do bairro, marcado numa onda depois do drift. */
    REGION,
}

/** Um X da marcação automática e o instante (ms desde o início) em que ele aparece. */
data class TimedMark(val position: Position, val atMillis: Int, val source: MarkSource)

/** Varredura de linha ou coluna: sai da casa vizinha [from] e anda [cells] casas na direção (dRow, dCol). */
data class Sweep(val from: Position, val dRow: Int, val dCol: Int, val startMillis: Int, val cells: Int, val millisPerCell: Int)

/**
 * Coreografia da marcação automática (ver [build]). É pura e testável; a interface só
 * desenha o carrinho e cada X no instante indicado. O estado do jogo não depende disto:
 * os X já entram todos juntos na mesma jogada (ver [GameSession]).
 */
data class DriftPlan(
    val center: Position,
    /** Duração da volta completa do drift em torno do carro estacionado. */
    val orbitMillis: Int,
    val totalMillis: Int,
    val marks: List<TimedMark>,
    val sweeps: List<Sweep>,
) {
    companion object {
        /** As 8 vizinhas no sentido horário, começando pela de cima. */
        val RING: List<Pair<Int, Int>> = listOf(-1 to 0, -1 to 1, 0 to 1, 1 to 1, 1 to 0, 1 to -1, 0 to -1, -1 to -1)

        /** Instante em que o carrinho passa pela vizinha de índice [k] de [RING]. */
        fun ringMillis(k: Int, orbitMillis: Int): Int = ((k + 0.5f) / RING.size * orbitMillis).toInt()

        /**
         * Monta a coreografia:
         * 1. o carrinho dá uma volta de drift em torno da vaga, marcando as 8 casas vizinhas;
         * 2. ao passar pela vizinha da esquerda/direita, a linha inteira é varrida a partir
         *    dela; pela de cima/baixo, a coluna inteira;
         * 3. depois da volta, o restante do bairro é marcado numa onda a partir da vaga.
         *
         * [targets] são as casas que vão receber X; casas fora dele nunca aparecem no plano.
         */
        fun build(center: Position, size: Int, targets: Collection<Position>, millisPerCell: Int): DriftPlan {
            val step = (millisPerCell * 1.7f).toInt().coerceAtLeast(40)
            val orbit = step * RING.size
            val sweepStep = (millisPerCell * 0.45f).toInt().coerceAtLeast(16)
            val remaining = LinkedHashSet(targets)
            remaining.remove(center)
            val marks = ArrayList<TimedMark>(remaining.size)
            val sweeps = ArrayList<Sweep>(4)

            RING.forEachIndexed { k, (dr, dc) ->
                val at = ringMillis(k, orbit)
                val p = Position(center.row + dr, center.col + dc)
                if (remaining.remove(p)) marks += TimedMark(p, at, MarkSource.DRIFT)
                // Vizinha ortogonal: dispara a varredura da linha (ou coluna) naquela direção.
                if ((dr == 0) != (dc == 0) && p.row in 0 until size && p.col in 0 until size) {
                    var distance = 1
                    var q = Position(p.row + dr, p.col + dc)
                    while (q.row in 0 until size && q.col in 0 until size) {
                        if (remaining.remove(q)) {
                            marks += TimedMark(q, at + distance * sweepStep, if (dr == 0) MarkSource.ROW else MarkSource.COLUMN)
                        }
                        distance++
                        q = Position(q.row + dr, q.col + dc)
                    }
                    if (distance > 1) sweeps += Sweep(p, dr, dc, at, distance - 1, sweepStep)
                }
            }
            // Onda pelo resto do bairro (e qualquer casa que sobrar).
            remaining.sortedWith(compareBy({ it.chebyshevDistanceTo(center) }, { it.row }, { it.col })).forEach { p ->
                marks += TimedMark(p, orbit + (p.chebyshevDistanceTo(center) - 1).coerceAtLeast(0) * sweepStep * 2, MarkSource.REGION)
            }
            val end = maxOf(orbit, marks.maxOfOrNull { it.atMillis } ?: 0) + sweepStep * 4
            return DriftPlan(center, orbit, end, marks.sortedBy { it.atMillis }, sweeps)
        }
    }
}
