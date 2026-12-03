package com.miaugrid.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.miaugrid.app.di.AppContainer
import com.miaugrid.core.endless.EndlessLevels
import com.miaugrid.core.game.GameModeId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
    val loading: Boolean = true,
    /** Próxima fase infinita (ou a que está em andamento). */
    val level: Int = 0,
    val boardSize: Int = 0,
    val continueIsResume: Boolean = false,
    /** Fases vencidas no modo infinito. */
    val completed: Int = 0,
    val bestTimeForSize: Long? = null,
    val warnings: List<String> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    val ui: StateFlow<HomeUiState> = combine(container.playerData.progress, container.playerData.loaded) { p, loaded -> p to loaded }
        .mapLatest { (progress, loaded) ->
            if (!loaded) return@mapLatest HomeUiState()
            if (progress.endlessSeed == 0L) {
                // Primeira vez (ou progresso apagado): cria a semente; o fluxo emite de novo.
                container.endlessSeed()
                return@mapLatest HomeUiState()
            }
            val seed = progress.endlessSeed
            val level = progress.endlessLevel.coerceAtLeast(1)
            // Deixa a fase pronta antes do toque em "Jogar".
            container.endless.prefetch(seed, level)
            val saved = container.playerData.loadSavedGame(GameModeId.CLASSIC)
            val size = EndlessLevels.sizeFor(level, seed)
            HomeUiState(
                loading = false,
                level = level,
                boardSize = size,
                continueIsResume = saved?.state?.levelId == EndlessLevels.idFor(seed, level),
                completed = level - 1,
                bestTimeForSize = progress.bestTimeBySize[size],
                warnings = container.playerData.loadWarnings,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())
}
