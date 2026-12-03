package com.miaugrid.core.endless

import com.miaugrid.core.model.Puzzle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/**
 * Entrega fases infinitas sem travar a tela: a geração roda em segundo plano e cada fase
 * é gerada uma única vez (pedidos repetidos aguardam o mesmo resultado). Enquanto o jogador
 * resolve uma fase, a próxima já é preparada com [prefetch].
 */
class EndlessProvider(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val capacity: Int = 6,
) {
    private val jobs = LinkedHashMap<Pair<Long, Int>, Deferred<Puzzle>>()

    /** Começa a gerar a fase em segundo plano, se ainda não estiver pronta. */
    fun prefetch(seed: Long, level: Int) {
        if (level >= 1) request(seed, level)
    }

    suspend fun puzzle(seed: Long, level: Int): Puzzle = request(seed, level).await()

    /** A fase já está pronta (sem espera)? */
    fun isReady(seed: Long, level: Int): Boolean = synchronized(jobs) { jobs[seed to level]?.isCompleted == true }

    private fun request(seed: Long, level: Int): Deferred<Puzzle> = synchronized(jobs) {
        val key = seed to level
        jobs[key]?.takeUnless { it.isCancelled }?.let { return it }
        val job = scope.async(dispatcher) { EndlessLevels.puzzle(seed, level) }
        jobs[key] = job
        while (jobs.size > capacity) jobs.remove(jobs.keys.first())
        job
    }
}
