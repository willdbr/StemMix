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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme=darkColorScheme()) { StemMixScreen() } }
    }
}

@Composable
fun StemMixScreen(vm: StemMixViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(vm::selectAudio) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text("STEMMIX",style=MaterialTheme.typography.headlineLarge)
        Text("Separe. Controle. Toque junto.",style=MaterialTheme.typography.bodyLarge)
        Text("Processamento direto no celular • funciona offline após baixar o modelo.",style=MaterialTheme.typography.bodySmall)
        Button(onClick={picker.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()) {
            Text(if(state.fileName.isBlank()) "Escolher música do aparelho" else state.fileName)
        }
        Button(onClick=vm::separate,enabled=state.selectedUri!=null && !state.loading,modifier=Modifier.fillMaxWidth()) {
            Text(if(state.loading) "Processando no aparelho..." else "Separar faixas")
        }
        if(state.loading) LinearProgressIndicator(progress={state.progress},modifier=Modifier.fillMaxWidth())
        Text(state.message,color=MaterialTheme.colorScheme.secondary)
        if(state.engineInfo.isNotBlank()) Text(state.engineInfo,style=MaterialTheme.typography.bodySmall)
        if(state.stems.isNotEmpty()) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick=vm::play) { Text("▶ Tocar") }
                OutlinedButton(onClick=vm::pause) { Text("Ⅱ Pausar") }
                OutlinedButton(onClick=vm::stop) { Text("Parar") }
            }
            state.stems.forEach { stem ->
                Column(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(stem.name,style=MaterialTheme.typography.titleMedium)
                        Text("${(stem.volume*100).toInt()}%")
                    }
                    Slider(value=stem.volume,onValueChange={vm.setVolume(stem.name,it)})
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick={vm.toggleMute(stem.name)}) { Text(if(stem.muted) "Ativar" else "Mudo") }
                        TextButton(onClick={vm.solo(stem.name)}) { Text("Solo") }
                    }
                }
                HorizontalDivider()
            }
        }
        Text("A música é processada localmente. O único download é o modelo de IA, na primeira utilização.",style=MaterialTheme.typography.bodySmall)
    }
}