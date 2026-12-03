package com.stemmix.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StemMixApp() }
    }
}

@Composable
fun StemMixApp(vm: StemMixViewModel = viewModel()) {
    var darkMode by rememberSaveable { mutableStateOf(true) }
    MaterialTheme(colorScheme = if (darkMode) darkColorScheme() else lightColorScheme()) {
        StemMixScreen(vm = vm, darkMode = darkMode, onDarkModeChange = { darkMode = it })
    }
}

@Composable
fun StemMixScreen(
    vm: StemMixViewModel,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit
) {
    val state by vm.state.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(vm::selectAudio)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("STEMMIX", style = MaterialTheme.typography.headlineLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (darkMode) "Escuro" else "Claro", style = MaterialTheme.typography.labelMedium)
                Switch(checked = darkMode, onCheckedChange = onDarkModeChange)
            }
        }
        Text("Separe. Controle. Toque junto.", style = MaterialTheme.typography.bodyLarge)
        Text("Processamento direto no celular • funciona offline após baixar o modelo.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.fileName.isBlank()) "Escolher música do aparelho" else state.fileName)
        }
        Button(
            onClick = vm::separate,
            enabled = state.selectedUri != null && !state.loading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (state.loading) "Processando no aparelho..." else "Separar faixas")
        }
        if (state.loading) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    if (!state.progressIndeterminate) Text("${(state.progress * 100).toInt()}%")
                }
                if (state.progressIndeterminate) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { state.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
            }
        } else {
            Text(state.message, color = MaterialTheme.colorScheme.secondary)
        }
        if (state.engineInfo.isNotBlank()) Text(state.engineInfo, style = MaterialTheme.typography.bodySmall)
        if (state.stems.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::play) { Text("▶ Tocar") }
                OutlinedButton(onClick = vm::pause) { Text("Ⅱ Pausar") }
                OutlinedButton(onClick = vm::stop) { Text("Parar") }
            }
            state.stems.forEach { stem ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stem.name, style = MaterialTheme.typography.titleMedium)
                        Text("${(stem.volume * 100).toInt()}%")
                    }
                    Slider(value = stem.volume, onValueChange = { vm.setVolume(stem.name, it) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.toggleMute(stem.name) }) { Text(if (stem.muted) "Ativar" else "Mudo") }
                        TextButton(onClick = { vm.solo(stem.name) }) { Text("Solo") }
                    }
                }
                HorizontalDivider()
            }
        }
        Text(
            "A música é processada localmente. O único download é o modelo de IA, na primeira utilização.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
