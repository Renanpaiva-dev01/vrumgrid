import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.miaugrid.app.ui.components.CarIcon
import com.miaugrid.app.ui.components.LocalCarLook
import com.miaugrid.app.ui.components.toLook
import com.miaugrid.app.ui.game.DriveAnimation
import com.miaugrid.app.ui.game.GameScreen
import com.miaugrid.app.ui.game.GameUiState
import com.miaugrid.app.ui.theme.MiauGridTheme
import com.miaugrid.core.endless.EndlessLevels
import com.miaugrid.core.game.DriftPlan
import com.miaugrid.core.game.GameAction
import com.miaugrid.core.game.GameModeConfig
import com.miaugrid.core.game.GameSession
import com.miaugrid.core.settings.CarBody
import com.miaugrid.core.settings.CarDecal
import com.miaugrid.core.settings.CarStyle
import com.miaugrid.core.settings.UserSettings
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** Renderiza prévias das telas em PNG (Compose desktop, sem Android). */
fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "previews").apply { mkdirs() }
    val puzzle = EndlessLevels.puzzle(0x7E57L, 20)
    val session = GameSession(puzzle, GameModeConfig.CLASSIC)
    var state = session.newGame("p")
    val sol = puzzle.solution.positions().sortedBy { it.row }
    state = session.reduce(state, GameAction.PlaceCat(sol[0], autoMark = true)).state
    state = session.reduce(state, GameAction.PlaceCat(sol[3], autoMark = false)).state
    val target = sol[4]
    val outcome = session.reduce(state, GameAction.PlaceCat(target, autoMark = true))
    val auto = (outcome.state.history.last() as com.miaugrid.core.game.Move.PlaceCat).autoMarked
    val plan = DriftPlan.build(target, puzzle.size, auto, 95)
    val car = CarStyle(CarBody.SPORT, 0xFFE5383B, 0xFFFFFFFF, CarDecal.STRIPES, 7)

    for (dark in listOf(false, true)) {
        val ui = GameUiState(
            loading = false, puzzle = puzzle, game = outcome.state, title = "Fase 20",
            subtitle = "${puzzle.size}x${puzzle.size} · Médio", blocked = session.blockedCells(outcome.state),
            settings = UserSettings(car = car), drive = DriveAnimation(1, plan),
        )
        for (ms in listOf(400, 900, 1500)) {
            val scene = ImageComposeScene(1080, 2280, Density(2.75f)) {
                MiauGridTheme(darkTheme = dark) {
                    CompositionLocalProvider(LocalCarLook provides car.toLook()) {
                        GameScreen(
                            ui = ui, onTap = {}, onDoubleTap = {}, onDragMarks = { _, _ -> }, onUndo = {}, onHint = {},
                            onRestart = {}, onPause = {}, onSelectTool = {}, onHintAction = {}, onDismissHint = {},
                            onMessageShown = {}, onExit = {}, overlays = {},
                        )
                    }
                }
            }
            scene.render(0)
            var t = 0L
            while (t < ms * 1_000_000L) { t += 16_000_000L; scene.render(t) }
            val img = scene.render(t)
            File(out, "game_${if (dark) "dark" else "light"}_${ms}ms.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }
    }

    // Garagem: todos os modelos com pintura metálica.
    val scene = ImageComposeScene(1080, 760, Density(2.75f)) {
        MiauGridTheme(darkTheme = false) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val colors = listOf(0xFFE5383B, 0xFF1D5FA8, 0xFFFFC93C, 0xFF2E7D32, 0xFF6A1B9A, 0xFF37474F)
                for (row in 0 until 2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0 until 3) {
                        val k = row * 3 + i
                        val body = CarBody.entries[k]
                        CarIcon(CarStyle(body, colors[k], 0xFFFFFFFF, CarDecal.entries[k % CarDecal.entries.size], 42).toLook(), Modifier.size(120.dp), rotation = 0f)
                    }
                }
            }
        }
    }
    File(out, "cars.png").writeBytes(scene.render(0).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
    println("Prévias em ${out.absolutePath}")
}
