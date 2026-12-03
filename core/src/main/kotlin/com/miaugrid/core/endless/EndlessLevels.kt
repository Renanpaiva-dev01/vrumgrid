package com.miaugrid.core.endless

import com.miaugrid.core.generator.PuzzleGenerator
import com.miaugrid.core.model.Difficulty
import com.miaugrid.core.model.Puzzle

/**
 * Fases sem fim: cada fase é gerada na hora, a partir da semente do jogador e do número da
 * fase. A mesma semente e o mesmo número sempre produzem a mesma fase (assim uma partida
 * salva continua válida), mas cada jogador recebe uma sequência própria e aleatória.
 *
 * Toda fase passa pela verificação do gerador: tem solução, e ela é única.
 */
object EndlessLevels {

    /** Tamanho do tabuleiro: cresce aos poucos e, depois da fase 80, varia entre 8x8 e 10x10. */
    fun sizeFor(level: Int, seed: Long): Int = when {
        level <= 4 -> 5
        level <= 14 -> 6
        level <= 34 -> 7
        level <= 59 -> 8
        level <= 79 -> 9
        else -> 8 + Math.floorMod(mix(seed, level.toLong() * 31L), 3L).toInt()
    }

    /** Dificuldades aceitas: começa fácil e passa a misturar níveis mais difíceis. */
    fun accepts(level: Int, difficulty: Difficulty): Boolean = when {
        level <= 3 -> difficulty == Difficulty.EASY
        level <= 12 -> difficulty <= Difficulty.MEDIUM
        level <= 40 -> difficulty != Difficulty.EXPERT || level % 5 == 0
        else -> true
    }

    fun idFor(seed: Long, level: Int): String = "e$level-${java.lang.Long.toHexString(seed)}"

    /** Lê o número da fase de um id criado por [idFor]. */
    fun levelOf(id: String): Int? = id.removePrefix("e").substringBefore('-').toIntOrNull()?.takeIf { id.startsWith("e") && it >= 1 }

    /**
     * Gera a fase [level] (a partir de 1). Determinístico para a mesma semente. Se uma
     * rodada do gerador não achar uma fase com a dificuldade desejada, tenta outras sementes
     * derivadas e, em último caso, aceita qualquer dificuldade (nunca fica sem fase).
     */
    fun puzzle(seed: Long, level: Int): Puzzle {
        require(level >= 1) { "Fases começam em 1" }
        val size = sizeFor(level, seed)
        val id = idFor(seed, level)
        for (attempt in 0 until 40) {
            val relaxed = attempt >= 20
            PuzzleGenerator(mix(seed, level.toLong() * 1_000_003L + attempt)).generate(
                size,
                id,
                accept = { relaxed || accepts(level, it) },
                maxAttempts = 25,
            )?.let { return it }
        }
        error("Não foi possível gerar a fase $level")
    }

    /** Mistura de bits (SplitMix64) para sementes bem distribuídas. */
    fun mix(seed: Long, salt: Long): Long {
        var z = seed + salt * -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
