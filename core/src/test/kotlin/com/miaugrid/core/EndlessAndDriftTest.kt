package com.miaugrid.core

import com.miaugrid.core.endless.EndlessLevels
import com.miaugrid.core.game.DriftPlan
import com.miaugrid.core.game.GameModeConfig
import com.miaugrid.core.game.GameSession
import com.miaugrid.core.game.MarkSource
import com.miaugrid.core.model.Position
import com.miaugrid.core.progress.ProgressData
import com.miaugrid.core.progress.ProgressRules
import com.miaugrid.core.rules.RulesEngine
import com.miaugrid.core.solver.Solver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EndlessAndDriftTest {

    @Test fun `fases infinitas sempre tem solucao unica`() {
        val seed = 0x5EEDL
        for (level in listOf(1, 2, 5, 10, 15, 30, 50, 70, 90, 120, 333)) {
            val puzzle = EndlessLevels.puzzle(seed, level)
            assertEquals(EndlessLevels.sizeFor(level, seed), puzzle.size)
            assertTrue(RulesEngine.evaluate(puzzle.layout, puzzle.solution.positions()).isSolved)
            assertTrue("fase $level sem solução única", Solver.verifySolution(puzzle.layout, puzzle.givens, puzzle.solution, requireUnique = true))
            assertEquals(level, EndlessLevels.levelOf(puzzle.id))
        }
    }

    @Test fun `mesma semente e fase geram o mesmo tabuleiro, sementes diferentes geram outro`() {
        assertEquals(EndlessLevels.puzzle(7, 12), EndlessLevels.puzzle(7, 12))
        assertNotEquals(EndlessLevels.puzzle(7, 12).layout, EndlessLevels.puzzle(8, 12).layout)
    }

    @Test fun `primeiras fases sao faceis e pequenas`() {
        val p = EndlessLevels.puzzle(99, 1)
        assertEquals(5, p.size)
        assertEquals(com.miaugrid.core.model.Difficulty.EASY, p.difficulty)
    }

    @Test fun `progresso infinito cria semente e avanca`() {
        val start = ProgressRules.ensureEndless(ProgressData(), newSeed = { 1234L })
        assertEquals(1, start.endlessLevel)
        assertEquals(1234L, start.endlessSeed)
        // Já iniciado: não muda.
        assertEquals(start, ProgressRules.ensureEndless(start, newSeed = { 999L }))
        val won = ProgressRules.recordEndlessWin(start, level = 1, size = 5, timeMillis = 30_000)
        assertEquals(2, won.endlessLevel)
        assertEquals(30_000L, won.bestTimeBySize[5])
        // Vencer de novo uma fase antiga não faz voltar.
        val again = ProgressRules.recordEndlessWin(won.copy(endlessLevel = 5), level = 2, size = 5, timeMillis = 40_000)
        assertEquals(5, again.endlessLevel)
        assertEquals(30_000L, again.bestTimeBySize[5])
    }

    @Test fun `quem ja tinha campanha continua da fase seguinte`() {
        val old = ProgressData(completed = mapOf("c001" to com.miaugrid.core.progress.LevelRecord(1, 0), "c002" to com.miaugrid.core.progress.LevelRecord(1, 0)))
        assertEquals(3, ProgressRules.ensureEndless(old, newSeed = { 5L }).endlessLevel)
    }

    @Test fun `drift marca exatamente as casas da marcacao automatica`() {
        val puzzle = Fixtures.puzzle5
        val session = GameSession(puzzle, GameModeConfig.CLASSIC)
        for (center in puzzle.solution.positions()) {
            val targets = session.autoMarksFor(center, setOf(center), emptySet())
            val plan = DriftPlan.build(center, puzzle.size, targets, millisPerCell = 95)
            assertEquals(targets.toSet(), plan.marks.map { it.position }.toSet())
            assertEquals(targets.size, plan.marks.size)
            assertTrue(plan.marks.all { it.atMillis in 0..plan.totalMillis })
        }
    }

    @Test fun `vizinhas sao marcadas no drift e a linha e varrida a partir delas`() {
        val center = Position(4, 4)
        val n = 9
        val targets = buildList {
            for (c in 0 until n) if (c != 4) add(Position(4, c))
            for (r in 0 until n) if (r != 4) add(Position(r, 4))
            add(Position(3, 3)); add(Position(5, 5)); add(Position(3, 5)); add(Position(5, 3))
            add(Position(0, 0))
        }
        val plan = DriftPlan.build(center, n, targets, millisPerCell = 100)
        val byPos = plan.marks.associateBy { it.position }
        // Vizinhas: drift, em ordem horária a partir de cima.
        val ring = DriftPlan.RING.map { (dr, dc) -> byPos.getValue(Position(4 + dr, 4 + dc)) }
        assertTrue(ring.all { it.source == MarkSource.DRIFT })
        assertEquals(ring.sortedBy { it.atMillis }, ring)
        // Linha: varrida para a direita depois de passar por (4,5), mais longe = mais tarde.
        val right = (6 until n).map { byPos.getValue(Position(4, it)) }
        assertTrue(right.all { it.source == MarkSource.ROW && it.atMillis > byPos.getValue(Position(4, 5)).atMillis })
        assertEquals(right.sortedBy { it.atMillis }, right)
        // Coluna: para cima depois de (3,4).
        assertTrue((0 until 3).all { byPos.getValue(Position(it, 4)).source == MarkSource.COLUMN })
        // O resto (bairro) vem depois da volta completa.
        assertEquals(MarkSource.REGION, byPos.getValue(Position(0, 0)).source)
        assertTrue(byPos.getValue(Position(0, 0)).atMillis >= plan.orbitMillis)
        assertEquals(4, plan.sweeps.size)
    }

    @Test fun `drift no canto nao sai do tabuleiro`() {
        val plan = DriftPlan.build(Position(0, 0), 5, listOf(Position(0, 1), Position(1, 1), Position(1, 0), Position(0, 4), Position(4, 0)), 95)
        assertTrue(plan.marks.all { it.position.row in 0 until 5 && it.position.col in 0 until 5 })
        assertEquals(2, plan.sweeps.size)
    }
}
