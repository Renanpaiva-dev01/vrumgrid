package com.miaugrid.app.ui.home

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.miaugrid.app.ui.components.CarIcon
import com.miaugrid.app.ui.components.DrivingRoad
import com.miaugrid.app.ui.components.LocalCarLook
import com.miaugrid.app.ui.components.pressScale
import com.miaugrid.app.ui.components.formatDuration
import com.miaugrid.app.ui.theme.Metal
import com.miaugrid.app.ui.theme.Road
import com.miaugrid.app.ui.theme.metalSurface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onPlayLevel: (Int) -> Unit,
    onOpenDaily: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGarage: () -> Unit = {},
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val look = LocalCarLook.current
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "VrumGrid",
                    style = MaterialTheme.typography.displayMedium.copy(
                        brush = Brush.verticalGradient(Metal.paintColors(Road.RacingOrange)),
                        shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 5f), 8f),
                    ),
                    modifier = Modifier.testTag("home_title"),
                )
                Text(
                    "Estacione um carro em cada linha, coluna e bairro. Carros não podem se encostar, nem na diagonal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                DrivingRoad(look, height = 64.dp)
                Spacer(Modifier.height(16.dp))

                Staggered(0) {
                    PlayButton(
                        label = when {
                            ui.loading -> "Carregando…"
                            ui.continueIsResume -> "Continuar fase ${ui.level}"
                            else -> "Jogar fase ${ui.level}"
                        },
                        enabled = !ui.loading,
                        onClick = { if (!ui.loading) onPlayLevel(ui.level) },
                    )
                }
                if (!ui.loading) {
                    Spacer(Modifier.height(10.dp))
                    Odometer(ui)
                }
                Spacer(Modifier.height(16.dp))

                Staggered(1) {
                    GarageCard(onOpenGarage)
                }
                Spacer(Modifier.height(12.dp))
                Staggered(2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MenuTile("Desafio diário", Icons.Filled.DateRange, Road.SignBlue, "open_daily", Modifier.weight(1f), onOpenDaily)
                        MenuTile("Estatísticas", Icons.Filled.BarChart, Road.SignGreen, "open_stats", Modifier.weight(1f), onOpenStats)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Staggered(3) {
                    MenuTile("Configurações", Icons.Filled.Settings, Metal.GunmetalLight, "open_settings", Modifier.fillMaxWidth(), onOpenSettings, compact = true)
                }

                ui.warnings.forEach {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

            }
        }
    }
}

/** Entrada em cascata: cada bloco sobe e aparece um pouco depois do anterior. */
@Composable
private fun Staggered(index: Int, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = state,
        enter = fadeIn(tween(300, delayMillis = 80 * index)) + slideInVertically(tween(380, delayMillis = 80 * index)) { it / 3 },
    ) { content() }
}

@Composable
private fun PlayButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .pressScale(interaction)
            .metalSurface(RoundedCornerShape(32.dp), base = Road.RacingOrange, bevel = 2.dp)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.6f)
            .padding(horizontal = 20.dp)
            .testTag("play"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        Spacer(Modifier.size(8.dp))
        Text(label, style = MaterialTheme.typography.titleLarge, color = Color.White)
    }
}

/** Hodômetro do modo infinito: fases vencidas, próxima cidade e recorde do tamanho. */
@Composable
private fun Odometer(ui: HomeUiState) {
    Row(
        Modifier
            .fillMaxWidth()
            .metalSurface(RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("odometer"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dígitos de hodômetro: caixinhas escuras com número claro.
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ui.completed.toString().padStart(4, '0').forEach { d ->
                Text(
                    d.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier
                        .background(Metal.GunmetalDeep, RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp),
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text("fases vencidas · fases sem fim", style = MaterialTheme.typography.labelMedium, color = Color.White)
            val best = ui.bestTimeForSize?.let { " · recorde ${formatDuration(it)}" } ?: ""
            Text("Próxima cidade: ${ui.boardSize}x${ui.boardSize}$best", style = MaterialTheme.typography.bodySmall, color = Road.TaxiYellow)
        }
    }
}

@Composable
private fun GarageCard(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .metalSurface(RoundedCornerShape(20.dp), bevel = 2.dp)
            .border(2.dp, Road.TaxiYellow.copy(alpha = 0.8f), RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(14.dp)
            .testTag("open_garage"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarIcon(LocalCarLook.current, Modifier.size(64.dp), rotation = 90f)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Garagem", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("Troque modelo, cor, adesivo e número do seu carrinho", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun MenuTile(label: String, icon: ImageVector, color: Color, tag: String, modifier: Modifier, onClick: () -> Unit, compact: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .height(if (compact) 64.dp else 96.dp)
            .pressScale(interaction)
            .metalSurface(RoundedCornerShape(20.dp), base = color)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(14.dp)
            .testTag(tag),
        verticalArrangement = if (compact) Arrangement.Center else Arrangement.SpaceBetween,
    ) {
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                Spacer(Modifier.size(10.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
        } else {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, color = Color.White)
        }
    }
}
