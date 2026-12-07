package com.example.daw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val TRACKS = 4
private const val STEPS = 16
private val trackNames = listOf("Bumbo", "Caixa", "Chimbal", "Palma")
private val trackColors = listOf(
    Color(0xFFFF7043), Color(0xFFFFCA28), Color(0xFF66BB6A), Color(0xFF42A5F5)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NativeAudio.start()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                DawScreen()
            }
        }
    }

    override fun onDestroy() {
        NativeAudio.stop()
        super.onDestroy()
    }
}

@Composable
fun DawScreen() {
    var playing by remember { mutableStateOf(false) }
    var bpm by remember { mutableFloatStateOf(120f) }
    var currentStep by remember { mutableIntStateOf(-1) }

    // padrão inicial: batida básica para já soar algo ao apertar play
    val grid = remember {
        mutableStateListOf<Boolean>().apply {
            repeat(TRACKS * STEPS) { i ->
                val track = i / STEPS
                val step = i % STEPS
                add(
                    when (track) {
                        0 -> step % 4 == 0
                        1 -> step == 4 || step == 12
                        2 -> step % 2 == 0
                        else -> false
                    }
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        NativeAudio.setBpm(bpm)
        for (i in grid.indices) {
            NativeAudio.setStep(i / STEPS, i % STEPS, grid[i])
        }
        while (true) {
            currentStep = NativeAudio.currentStep()
            delay(16)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121212))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(onClick = {
                playing = !playing
                NativeAudio.setPlaying(playing)
            }) {
                Text(if (playing) "■ Parar" else "▶ Tocar")
            }
            Text("BPM ${bpm.toInt()}", color = Color.White)
            Slider(
                value = bpm,
                onValueChange = {
                    bpm = it
                    NativeAudio.setBpm(it)
                },
                valueRange = 60f..200f,
                modifier = Modifier.weight(1f)
            )
        }

        for (track in 0 until TRACKS) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    trackNames[track],
                    color = Color.White,
                    modifier = Modifier.width(72.dp)
                )
                for (step in 0 until STEPS) {
                    val index = track * STEPS + step
                    val on = grid[index]
                    val isCurrent = step == currentStep
                    val base = if (on) trackColors[track] else Color(0xFF2A2A2A)
                    val color = when {
                        isCurrent && on -> Color.White
                        isCurrent -> Color(0xFF555555)
                        step % 4 == 0 && !on -> Color(0xFF353535)
                        else -> base
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color)
                            .clickable {
                                grid[index] = !grid[index]
                                NativeAudio.setStep(track, step, grid[index])
                            }
                    )
                }
            }
        }
    }
}
