package dev.dsh.mobile.mesh.ui.components

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import dev.dsh.mobile.mesh.ui.theme.statusColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.ui.theme.DshTheme

/** Harness tool run states. */
enum class StateDotState { Idle, Running, Done, Warning, Error }

/** Small status dot; [Running] shows a 3x3 pixel-matrix chase with discrete 1s steps. */
@Composable
fun StateDot(
    state: StateDotState,
    size: Dp = 8.dp,
) {
    // Material has no success/running roles; the dot takes the scheme's own semantic colours and
    // the running state is carried by the chase animation rather than by a second hue.
    val color = when (state) {
        StateDotState.Idle -> MaterialTheme.colorScheme.outline
        StateDotState.Running -> statusColors.running
        StateDotState.Done -> statusColors.success
        StateDotState.Warning -> statusColors.warning
        StateDotState.Error -> MaterialTheme.colorScheme.error
    }
    if (state == StateDotState.Running) {
        // The chase visually steps once per second; a 60fps transition for that repainted the dot
        // on every frame. The lifecycle gate keeps the one-second clock quiet while the screen is
        // stopped, so a backgrounded list does not wake up for a dot nobody can see.
        var step by remember(state) { mutableIntStateOf(0) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(state, lifecycle) {
            if (state != StateDotState.Running) return@LaunchedEffect
            lifecycle.startedStates().collectLatest { started ->
                if (started) {
                    while (true) {
                        delay(1_000L)
                        step = (step + 1) % 9
                    }
                }
            }
        }
        Canvas(modifier = Modifier.size(size)) {
            drawHalo(color)
            drawPixelChase(color, step)
        }
    } else {
        Canvas(modifier = Modifier.size(size)) {
            drawHalo(color)
            drawCircle(color, radius = this.size.minDimension / 2f)
        }
    }
}

/** Soft 10%-alpha halo behind the core. */
private fun DrawScope.drawHalo(color: Color) {
    drawCircle(color.copy(alpha = 0.10f), radius = this.size.minDimension * 0.58f)
}

/** 3x3 pixel matrix, one cell lit per step in ring order with dimmed trailing cells. */
private fun DrawScope.drawPixelChase(color: Color, step: Int) {
    val ring = intArrayOf(0, 1, 2, 5, 8, 7, 6, 3, 4)
    val cell = size.minDimension / 3f
    val dot = cell * 0.74f
    val origin = Offset((size.width - cell * 3f) / 2f, (size.height - cell * 3f) / 2f)
    ring.forEachIndexed { index, cellIndex ->
        val row = cellIndex / 3
        val col = cellIndex % 3
        val alpha = when {
            index < step -> 0.45f
            index == step -> 1f
            else -> 0.12f
        }
        val topLeft = Offset(
            origin.x + col * cell + (cell - dot) / 2f,
            origin.y + row * cell + (cell - dot) / 2f,
        )
        drawRoundRect(
            color.copy(alpha = alpha),
            topLeft = topLeft,
            size = Size(dot, dot),
            cornerRadius = CornerRadius(dot * 0.25f, dot * 0.25f),
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun StateDotPreview() {
    DshTheme {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StateDot(StateDotState.Idle)
            StateDot(StateDotState.Running, size = 10.dp)
            StateDot(StateDotState.Done)
            StateDot(StateDotState.Warning)
            StateDot(StateDotState.Error)
        }
    }
}
