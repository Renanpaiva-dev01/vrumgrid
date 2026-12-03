package com.miaugrid.app.ui.game

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.miaugrid.app.audio.Sound
import com.miaugrid.app.di.AppContainer
import com.miaugrid.core.ads.AdPlacement
import com.miaugrid.core.ads.RewardedAdResult
import com.miaugrid.app.ui.components.label
import com.miaugrid.core.game.ActionOutcome
import com.miaugrid.core.game.DriftPlan
import com.miaugrid.core.game.GameAction
import com.miaugrid.core.game.GameEvent
import com.miaugrid.core.game.GameModeConfig
import com.miaugrid.core.game.GameModeId
import com.miaugrid.core.game.GameSession
import com.miaugrid.core.game.GameState
import com.miaugrid.core.game.GameStatus
import com.miaugrid.core.hints.Hint
import com.miaugrid.core.hints.HintEngine
import com.miaugrid.core.model.Position
import com.miaugrid.core.model.Puzzle
import com.miaugrid.core.persistence.SavedGame
import com.miaugrid.core.progress.ProgressRules
import com.miaugrid.core.recovery.RecoveryResult
import com.miaugrid.core.settings.ControlMode
import com.miaugrid.core.stats.StatsRules
import com.miaugrid.core.telemetry.AnalyticsEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

/** Efeitos de uma só vez para a interface (vibração). */
enum class HapticCue { LIGHT, ERROR }

/**
 * Liga a interface da partida ao núcleo. Não contém regras: toda jogada vira uma
 * [GameAction] reduzida por [GameSession]; aqui ficam efeitos (som, salvamento,
 * estatísticas, anúncios) e o estado de apresentação.
 */
class GameViewModel(
    private val container: AppContainer,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val mode: GameModeId = GameModeId.valueOf(checkNotNull(savedStateHandle.get<String>(ARG_MODE)))
    private val key: String = checkNotNull(savedStateHandle.get<String>(ARG_KEY))
    private val config = GameModeConfig.forId(mode)

    private val _ui = MutableStateFlow(GameUiState(config = config))
    val ui: StateFlow<GameUiState> = _ui.asStateFlow()

    private val _haptics = MutableStateFlow<Pair<Long, HapticCue>?>(null)
    val haptics: StateFlow<Pair<Long, HapticCue>?> = _haptics.asStateFlow()

    private var session: GameSession? = null
    private var contentVersion = 0
    /** Fase infinita atual (modo clássico). */
    private var level = 0
    /** Movimento criado pelo último toque simples (desfeito se ele virar toque duplo). */
    private var tapMove: com.miaugrid.core.game.Move? = null
    private var tapPosition: Position? = null
    private var timerJob: Job? = null
    private var inForeground = true
    private var lastTick = 0L
    private var lastSavedAt = 0L
    private var accountedPlayMillis = 0L
    private var eventCounter = 0L
    private var busy = false // impede transições duplicadas (anúncio, navegação)

    init {
        viewModelScope.launch {
            container.playerData.settings.collect { s -> _ui.update { it.copy(settings = s) } }
        }
        viewModelScope.launch { load() }
    }

    // ---------------------------------------------------------------- carregamento

    private suspend fun load() {
        try {
            val puzzle: Puzzle
            when (mode) {
                GameModeId.CLASSIC -> {
                    level = key.toIntOrNull()?.takeIf { it >= 1 } ?: return fail("Fase inválida.")
                    val seed = container.endlessSeed()
                    puzzle = container.endless.puzzle(seed, level)
                    // Enquanto esta fase é jogada, a próxima já vai sendo gerada.
                    container.endless.prefetch(seed, level + 1)
                    contentVersion = ENDLESS_CONTENT_VERSION
                    _ui.update {
                        it.copy(title = "Fase $level", subtitle = "${puzzle.size}x${puzzle.size} · ${puzzle.difficulty.label()}")
                    }
                }
                GameModeId.DAILY -> {
                    val day = key.toLongOrNull() ?: return fail("Desafio inválido.")
                    puzzle = withContext(Dispatchers.Default) { container.dailyChallenges.puzzleFor(day) }
                    contentVersion = DAILY_CONTENT_VERSION
                    _ui.update { it.copy(title = "Desafio diário", subtitle = "${LocalDate.ofEpochDay(day)} · ${puzzle.size}x${puzzle.size}") }
                }
            }
            val session = GameSession(puzzle, config).also { this.session = it }
            val saved = container.playerData.loadSavedGame(mode)
            val restored = saved?.takeIf {
                it.contentVersion == contentVersion && session.isCompatible(it.state)
            }?.state
            val state = restored ?: session.newGame(UUID.randomUUID().toString())
            accountedPlayMillis = state.elapsedMillis
            if (restored == null) onNewGameStarted(state)
            _ui.update {
                it.copy(
                    loading = false,
                    puzzle = puzzle,
                    game = state,
                    blocked = session.blockedCells(state),
                    overlay = if (state.status == GameStatus.LOST) Overlay.Defeat() else Overlay.None,
                ).withRecovery(session, state)
            }
            if (state.status == GameStatus.WON) {
                // Partida já vencida (salvamento antigo): começa de novo.
                dispatch(GameAction.Restart)
            }
            container.adService.preload()
            startTimer()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            fail("Não foi possível carregar a fase.")
        }
    }

    private fun fail(message: String) {
        _ui.update { it.copy(loading = false, error = message) }
    }

    private suspend fun onNewGameStarted(state: GameState) {
        val today = LocalDate.now().toEpochDay()
        container.playerData.updateStats { StatsRules.onGameStarted(it, today) }
        if (mode == GameModeId.CLASSIC) container.playerData.updateProgress { it.copy(lastPlayedLevelId = state.levelId) }
        container.analytics.track(AnalyticsEvent.LevelStarted(state.levelId))
        save(state)
    }

    // ---------------------------------------------------------------- toques

    /**
     * Toque simples, aplicado na hora (sem esperar para ver se vira toque duplo). Se o
     * segundo toque vier, [onCellDoubleTap] desfaz este movimento antes de estacionar.
     */
    fun onCellTap(position: Position) {
        val state = _ui.value
        if (!state.interactive) return
        val game = state.game ?: return
        _ui.update { it.copy(selected = position) }
        val useCarTool = state.settings.controlMode == ControlMode.TOOL_SELECT && state.tool == Tool.CAR
        val outcome = when {
            position in game.cats -> if (useCarTool) dispatch(GameAction.RemoveCat(position)) else null
            useCarTool -> dispatch(GameAction.PlaceCat(position, autoMark = state.settings.autoMarkWithCar))
            else -> dispatch(GameAction.ToggleMark(position))
        }
        tapMove = outcome?.takeIf { it.changed }?.state?.history?.lastOrNull()
        tapPosition = position
    }

    /** Toque duplo: estaciona um carro (ou retira um carro do jogador). */
    fun onCellDoubleTap(position: Position) {
        val state = _ui.value
        if (!state.interactive) return
        // Com a ferramenta "carro", o primeiro toque já estacionou (ou retirou) o carro.
        if (state.settings.controlMode == ControlMode.TOOL_SELECT && state.tool == Tool.CAR) return
        val pending = tapMove
        tapMove = null
        if (pending != null && tapPosition == position && state.game?.history?.lastOrNull() === pending) {
            dispatch(GameAction.Undo)
        }
        val game = _ui.value.game ?: return
        _ui.update { it.copy(selected = position) }
        if (position in game.cats) {
            dispatch(GameAction.RemoveCat(position))
        } else {
            dispatch(GameAction.PlaceCat(position, autoMark = state.settings.autoMarkWithCar))
        }
    }

    fun onDragMarks(cells: List<Position>, marked: Boolean) {
        if (!_ui.value.interactive || cells.isEmpty()) return
        dispatch(GameAction.SetMarks(cells, marked))
    }

    fun onSelectTool(tool: Tool) = _ui.update { it.copy(tool = tool) }

    /** O tabuleiro avisa que o carro terminou o percurso; evita repetir a animação ao voltar à tela. */
    fun onDriveFinished(id: Long) = _ui.update { if (it.drive?.id == id) it.copy(drive = null) else it }

    fun onUndo() {
        if (_ui.value.interactive) dispatch(GameAction.Undo)
    }

    fun onRestartRequested() {
        val state = _ui.value
        val game = state.game ?: return
        val needsConfirm = state.settings.confirmRestart && game.status == GameStatus.PLAYING && game.history.isNotEmpty()
        if (needsConfirm) _ui.update { it.copy(overlay = Overlay.ConfirmRestart) } else restart()
    }

    fun onRestartConfirmed() = restart()

    private fun restart() {
        // Contabiliza o tempo da tentativa anterior antes de zerar o cronômetro.
        _ui.value.game?.let { previous -> viewModelScope.launch { addPlayTime(previous) } }
        _ui.update { it.copy(overlay = Overlay.None, hint = null, feedback = null, selected = null) }
        dispatch(GameAction.Restart)
    }

    fun onPause() {
        if (_ui.value.game?.status == GameStatus.PLAYING) _ui.update { it.copy(overlay = Overlay.Paused) }
        saveNow()
    }

    fun onDismissOverlay() {
        _ui.update { s ->
            when (s.overlay) {
                Overlay.Paused, Overlay.ConfirmRestart, Overlay.HintAdOffer -> s.copy(overlay = Overlay.None)
                else -> s
            }
        }
    }

    fun onMessageShown() = _ui.update { it.copy(message = null) }

    // ---------------------------------------------------------------- dicas

    fun onHint() {
        val state = _ui.value
        if (!state.interactive || state.hint != null) return
        val game = state.game ?: return
        when {
            game.freeHintsLeft > 0 -> viewModelScope.launch { revealHint(paidWithAd = false) }
            config.hints.rewardedAdForExtraHints && container.adService.isEnabled ->
                _ui.update { it.copy(overlay = Overlay.HintAdOffer) }
            else -> _ui.update { it.copy(message = "Sem dicas disponíveis nesta fase.") }
        }
    }

    fun onWatchAdForHint() {
        if (busy) return
        busy = true
        _ui.update { it.copy(overlay = Overlay.HintAdLoading) }
        viewModelScope.launch {
            try {
                val result = container.adService.showRewarded(AdPlacement.EXTRA_HINT)
                container.analytics.track(AnalyticsEvent.AdResult("EXTRA_HINT", result.javaClass.simpleName))
                when (result) {
                    is RewardedAdResult.Rewarded -> {
                        _ui.update { it.copy(overlay = Overlay.None) }
                        revealHint(paidWithAd = true)
                    }
                    RewardedAdResult.DismissedWithoutReward ->
                        _ui.update { it.copy(overlay = Overlay.None, message = "O anúncio foi fechado antes do fim. Nenhuma dica foi liberada.") }
                    RewardedAdResult.NotAvailable ->
                        _ui.update { it.copy(overlay = Overlay.None, message = "Nenhum anúncio disponível agora. Tente de novo em instantes.") }
                    is RewardedAdResult.Failed ->
                        _ui.update { it.copy(overlay = Overlay.None, message = "Não foi possível exibir o anúncio.") }
                }
            } finally {
                busy = false
            }
        }
    }

    private suspend fun revealHint(paidWithAd: Boolean) {
        val session = session ?: return
        val game = _ui.value.game ?: return
        val hint = withContext(Dispatchers.Default) { HintEngine.findHint(session.puzzle, game) }
        if (hint == null) {
            _ui.update { it.copy(message = "Nada a sugerir: o tabuleiro já está completo.") }
            return
        }
        val outcome = dispatch(GameAction.ConsumeHint(paidWithAd)) ?: return
        if (outcome.events.none { it is GameEvent.HintConsumed }) return
        container.playerData.updateStats(StatsRules::onHint)
        container.analytics.track(AnalyticsEvent.HintUsed(game.levelId, hint.javaClass.simpleName))
        container.soundPlayer.play(Sound.HINT)
        _ui.update { it.copy(hint = HintFormatter.describe(hint, config.hints.allowReveal)) }
    }

    fun onHintAction() {
        val hint = _ui.value.hint?.hint ?: return
        val game = _ui.value.game ?: return
        val autoMark = _ui.value.settings.autoMarkWithCar
        _ui.update { it.copy(hint = null) }
        when (hint) {
            is Hint.MarkedSolutionCell -> dispatch(GameAction.SetMarks(hint.cells.toList(), false))
            is Hint.WrongCats -> hint.cells.forEach { dispatch(GameAction.RemoveCat(it)) }
            is Hint.ForcedPlacement -> if (config.hints.allowReveal) dispatch(GameAction.RevealCat(hint.position, autoMark))
            is Hint.CorrectPosition -> if (config.hints.allowReveal) dispatch(GameAction.RevealCat(hint.position, autoMark))
            is Hint.Elimination -> dispatch(GameAction.SetMarks(hint.cells.filter { it !in game.cats }, true))
        }
    }

    fun onDismissHint() = _ui.update { it.copy(hint = null) }

    // ---------------------------------------------------------------- derrota e recuperação

    fun onRecoverWithAd() {
        val session = session ?: return
        val game = _ui.value.game ?: return
        val defeatId = game.currentDefeatId ?: return
        if (busy || !session.canOfferRecovery(game)) return
        busy = true
        _ui.update { it.copy(overlay = Overlay.Recovering) }
        viewModelScope.launch {
            try {
                val result = container.recoveryCoordinator.request(defeatId)
                container.analytics.track(AnalyticsEvent.AdResult("RECOVERY", result.javaClass.simpleName))
                when (result) {
                    is RecoveryResult.Granted -> {
                        val outcome = dispatch(GameAction.ApplyRecovery(result.defeatId))
                        if (outcome?.events?.any { it is GameEvent.Recovered } == true) {
                            container.playerData.updateStats(StatsRules::onRecovery)
                            _ui.update { it.copy(overlay = Overlay.None, message = "Você ganhou mais uma chance!") }
                        } else {
                            _ui.update { it.copy(overlay = Overlay.Defeat("A recuperação não pôde ser aplicada.")) }
                        }
                    }
                    RecoveryResult.NoReward ->
                        _ui.update { it.copy(overlay = Overlay.Defeat("O anúncio foi fechado antes do fim, então nenhuma vida foi recuperada.")) }
                    RecoveryResult.AdUnavailable ->
                        _ui.update { it.copy(overlay = Overlay.Defeat("Nenhum anúncio disponível agora. Você pode tentar de novo, reiniciar ou sair.")) }
                    is RecoveryResult.AdFailed ->
                        _ui.update { it.copy(overlay = Overlay.Defeat("Não foi possível exibir o anúncio. Você pode reiniciar ou sair.")) }
                    RecoveryResult.AlreadyGranted, RecoveryResult.Busy ->
                        _ui.update { it.copy(overlay = Overlay.Defeat()) }
                }
            } finally {
                busy = false
            }
        }
    }

    // ---------------------------------------------------------------- saída e próxima fase

    /**
     * Sai da partida. Depois de uma vitória pode exibir um intersticial (conforme a
     * frequência); a navegação acontece mesmo se o anúncio falhar.
     */
    fun onLeave(navigate: () -> Unit) = leave(navigate)

    fun onNextLevel(navigate: (levelKey: String) -> Unit) {
        if (mode != GameModeId.CLASSIC || level < 1) return
        leave { navigate((level + 1).toString()) }
    }

    private fun leave(navigate: () -> Unit) {
        if (busy) return
        busy = true
        saveNow()
        val won = _ui.value.game?.status == GameStatus.WON
        viewModelScope.launch {
            try {
                if (won) container.adService.maybeShowInterstitial()
            } finally {
                navigate()
                busy = false
            }
        }
    }

    // ---------------------------------------------------------------- ciclo de vida

    fun onAppPaused() {
        inForeground = false
        saveNow()
    }

    fun onAppResumed() {
        inForeground = true
        lastTick = SystemClock.elapsedRealtime()
    }

    override fun onCleared() {
        // viewModelScope já foi cancelado: grava no escopo da aplicação.
        val game = _ui.value.game ?: return
        container.applicationScope.launch { persist(game) }
    }

    // ---------------------------------------------------------------- núcleo da reação a jogadas

    private fun dispatch(action: GameAction): ActionOutcome? {
        val session = session ?: return null
        val current = _ui.value.game ?: return null
        val outcome = session.reduce(current, action)
        if (!outcome.changed) return outcome
        val state = outcome.state
        _ui.update { ui ->
            ui.copy(
                game = state,
                blocked = if (state.cats != current.cats) session.blockedCells(state) else ui.blocked,
                hint = if (action is GameAction.Tick || action is GameAction.ConsumeHint) ui.hint else null,
            ).withRecovery(session, state)
        }
        outcome.events.forEach { handleEvent(it, state) }
        if (action !is GameAction.Tick) save(state)
        return outcome
    }

    private fun handleEvent(event: GameEvent, state: GameState) {
        when (event) {
            is GameEvent.CatPlaced -> {
                container.soundPlayer.play(if (event.autoMarked.isEmpty()) Sound.PLACE else Sound.DRIFT)
                haptic(HapticCue.LIGHT)
                val drive = event.autoMarked.takeIf { it.isNotEmpty() }?.let {
                    DriveAnimation(++eventCounter, DriftPlan.build(event.position, state.size, it, _ui.value.settings.carSpeed.millisPerCell))
                }
                _ui.update { it.copy(pulse = PlacementPulse(++eventCounter, event.position), feedback = null, drive = drive ?: it.drive) }
            }
            is GameEvent.CatRejected -> {
                container.soundPlayer.play(Sound.ERROR)
                haptic(HapticCue.ERROR)
                val message = HintFormatter.rejection(event.check) + if (event.lifeLost) " −1 vida" else ""
                _ui.update {
                    it.copy(feedback = Feedback(++eventCounter, event.check.position, event.check.conflictingCells, message))
                }
                viewModelScope.launch { container.playerData.updateStats(StatsRules::onMistake) }
            }
            is GameEvent.MarksChanged -> container.soundPlayer.play(Sound.MARK)
            is GameEvent.CatRemoved -> container.soundPlayer.play(Sound.MARK)
            is GameEvent.Undone -> _ui.update { it.copy(feedback = null, drive = null) }
            GameEvent.Restarted -> {
                accountedPlayMillis = 0
                _ui.update { it.copy(overlay = Overlay.None, feedback = null, hint = null, drive = null) }
            }
            GameEvent.Won -> onWon(state)
            is GameEvent.Lost -> {
                container.soundPlayer.play(Sound.LOSE)
                _ui.update { it.copy(overlay = Overlay.Defeat(), hint = null) }
                viewModelScope.launch { container.playerData.updateStats(StatsRules::onLoss) }
                container.analytics.track(AnalyticsEvent.LevelLost(state.levelId))
            }
            is GameEvent.Recovered, is GameEvent.HintConsumed, is GameEvent.Ignored -> Unit
        }
    }

    private fun onWon(state: GameState) {
        container.adService.onLevelCompleted()
        container.analytics.track(AnalyticsEvent.LevelWon(state.levelId, state.elapsedMillis, state.mistakes))
        viewModelScope.launch {
            var newRecord = false
            var note: String? = null
            when (mode) {
                GameModeId.CLASSIC -> {
                    val previous = container.playerData.progress.value.bestTimeBySize[state.size]
                    newRecord = previous != null && state.elapsedMillis < previous
                    container.playerData.updateProgress {
                        ProgressRules.recordEndlessWin(it, level, state.size, state.elapsedMillis)
                    }
                }
                GameModeId.DAILY -> {
                    val day = key.toLong()
                    val today = LocalDate.now().toEpochDay()
                    var counted = false
                    container.playerData.updateDaily { data ->
                        val (updated, ok) = container.dailyChallenges.recordCompletion(data, day, today, state.elapsedMillis)
                        counted = ok
                        updated
                    }
                    note = if (counted) "Desafio de hoje concluído!" else "Este desafio não conta para a sequência (já concluído ou data diferente de hoje)."
                }
            }
            container.playerData.updateStats { StatsRules.onWin(it, state.size, state.elapsedMillis) }
            addPlayTime(state)
            container.playerData.clearSavedGame(mode)
            // Deixa o carrinho terminar o trajeto antes da comemoração.
            val drive = _ui.value.drive
            if (drive != null) delay((drive.plan.totalMillis + 250L).coerceAtMost(MAX_VICTORY_DELAY_MS))
            container.soundPlayer.play(Sound.WIN)
            _ui.update {
                it.copy(
                    hint = null,
                    overlay = Overlay.Victory(
                        VictoryInfo(state.elapsedMillis, state.mistakes, newRecord, hasNextLevel = mode == GameModeId.CLASSIC, note = note),
                    ),
                )
            }
        }
    }

    private fun haptic(cue: HapticCue) {
        if (_ui.value.settings.hapticsEnabled) _haptics.value = (++eventCounter) to cue
    }

    // ---------------------------------------------------------------- cronômetro

    private fun startTimer() {
        timerJob?.cancel()
        lastTick = SystemClock.elapsedRealtime()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(TICK_MS)
                val now = SystemClock.elapsedRealtime()
                val delta = now - lastTick
                lastTick = now
                val ui = _ui.value
                if (inForeground && ui.overlay == Overlay.None && ui.game?.status == GameStatus.PLAYING) {
                    dispatch(GameAction.Tick(delta))
                    if (now - lastSavedAt > PERIODIC_SAVE_MS) saveNow()
                }
            }
        }
    }

    // ---------------------------------------------------------------- persistência

    private fun save(state: GameState) {
        lastSavedAt = SystemClock.elapsedRealtime()
        viewModelScope.launch { persist(state) }
    }

    private fun saveNow() {
        _ui.value.game?.let { save(it) }
    }

    private suspend fun persist(state: GameState) {
        if (state.status == GameStatus.WON) return
        container.playerData.saveGame(SavedGame(state, contentVersion))
        addPlayTime(state)
    }

    private suspend fun addPlayTime(state: GameState) {
        val delta = state.elapsedMillis - accountedPlayMillis
        if (delta > 0) {
            accountedPlayMillis = state.elapsedMillis
            container.playerData.updateStats { StatsRules.addPlayTime(it, delta) }
        }
    }

    private fun GameUiState.withRecovery(session: GameSession, state: GameState) = copy(
        adsEnabled = container.adService.isEnabled,
        canRecover = session.canOfferRecovery(state),
        recoveriesLeft = (config.recovery.maxRecoveriesPerGame - state.recoveriesUsed).coerceAtLeast(0),
    )

    companion object {
        const val ARG_MODE = "mode"
        const val ARG_KEY = "key"
        private const val TICK_MS = 1_000L
        private const val PERIODIC_SAVE_MS = 15_000L
        private const val MAX_VICTORY_DELAY_MS = 3_000L
        /** Partidas salvas da campanha antiga (versão 1) não valem no modo infinito. */
        private const val ENDLESS_CONTENT_VERSION = 2
        /** Desafios diários são gerados pelo algoritmo; mudar o gerador exige mudar esta versão. */
        private const val DAILY_CONTENT_VERSION = 1

        fun dailyKey(epochDay: Long) = epochDay.toString()
    }
}
