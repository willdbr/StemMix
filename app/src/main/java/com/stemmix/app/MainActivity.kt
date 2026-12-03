package com.stemmix.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

private val Ink = Color(0xFF090B0F)
private val Panel = Color(0xFF171B22)
private val Gold = Color(0xFFE2B95B)
private val Navy = Color(0xFF14263D)
private val LightBg = Color(0xFFF2F4F7)
private val LightPanel = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StemMixApp() }
    }
}

@Composable
fun StemMixApp(vm: StemMixViewModel = viewModel()) {
    var darkMode by rememberSaveable { mutableStateOf(true) }
    val colors = if (darkMode) darkColorScheme(
        primary = Gold, onPrimary = Ink, secondary = Gold, background = Ink,
        onBackground = Color(0xFFF4F5F7), surface = Panel, onSurface = Color(0xFFF4F5F7),
        surfaceVariant = Color(0xFF252B35), onSurfaceVariant = Color(0xFFB8C0CC),
        outline = Color(0xFF454D59)
    ) else lightColorScheme(
        primary = Navy, onPrimary = Color.White, secondary = Color(0xFF9A762C),
        background = LightBg, onBackground = Color(0xFF111827), surface = LightPanel,
        onSurface = Color(0xFF111827), surfaceVariant = Color(0xFFE5E9EF),
        onSurfaceVariant = Color(0xFF536071), outline = Color(0xFFD0D6DF)
    )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            StemMixScreen(vm, darkMode) { darkMode = it }
        }
    }
}

@Composable
fun StemMixScreen(vm: StemMixViewModel, darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    val state by vm.state.collectAsState()
    val view = LocalView.current
    SideEffect { view.keepScreenOn = state.loading }
    var exportName by remember { mutableStateOf<String?>(null) }
    var presetExpanded by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> uri?.let(vm::selectAudio) }
    val zipExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? -> uri?.let(vm::exportZip) }
    val mixExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri: Uri? -> uri?.let(vm::exportMix) }
    val stemExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri: Uri? -> uri?.let { exportName?.let { name -> vm.exportStem(name, it) } } }
    val colors = MaterialTheme.colorScheme

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(colors.background).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("STEMMIX", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                Text("STUDIO DE ÁUDIO", style = MaterialTheme.typography.labelSmall, color = colors.secondary, letterSpacing = 2.sp)
            }
            Surface(shape = RoundedCornerShape(50), color = colors.surface, tonalElevation = 2.dp) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (darkMode) "☾" else "☀", color = colors.secondary)
                    Spacer(Modifier.width(6.dp))
                    Text(if (darkMode) "Escuro" else "Claro", style = MaterialTheme.typography.labelMedium)
                    Switch(checked = darkMode, onCheckedChange = onDarkModeChange, modifier = Modifier.height(32.dp))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Sua música. Suas faixas.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Separe instrumentos e controle cada elemento da mixagem.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }

        Card(colors = CardDefaults.cardColors(containerColor = colors.surface), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("PROJETO", style = MaterialTheme.typography.labelSmall, color = colors.secondary, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Text(if (state.fileName.isBlank()) "Nenhuma música selecionada" else state.fileName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.audioInfo.isNotBlank()) Text(state.audioInfo, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text("＋  Escolher música do aparelho") }
                Button(onClick = vm::separate, enabled = state.selectedUri != null && !state.loading, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(if (state.loading) "PROCESSANDO..." else "SEPARAR FAIXAS", fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                if (state.loading) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(state.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            if (!state.progressIndeterminate) Text("${(state.progress * 100).toInt()}%", color = colors.secondary, fontWeight = FontWeight.Bold)
                        }
                        if (state.progressIndeterminate) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress = { state.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = vm::cancelProcessing, modifier = Modifier.fillMaxWidth()) { Text("Cancelar processamento") }
                    }
                } else Text(state.message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }

        if (state.stems.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("MIXER", style = MaterialTheme.typography.labelSmall, color = colors.secondary, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                    Text("Suas ${state.stems.size} faixas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = vm::restoreAll) { Text("↺ Restaurar todas") }
            }

            Card(colors = CardDefaults.cardColors(containerColor = colors.surface), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TRANSPORTE", style = MaterialTheme.typography.labelSmall, color = colors.secondary, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = vm::play, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("▶ Tocar") }
                        OutlinedButton(onClick = vm::pause, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("Ⅱ Pausar") }
                        OutlinedButton(onClick = vm::stop, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("■ Parar") }
                    }
                    Slider(
                        value = if (state.durationMs > 0) state.positionMs.coerceIn(0,state.durationMs).toFloat() / state.durationMs else 0f,
                        onValueChange = { if (state.durationMs > 0) vm.seekTo((it * state.durationMs).toLong()) },
                        enabled = state.durationMs > 0
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatClock(state.positionMs), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Text(formatClock(state.durationMs), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    HorizontalDivider(color = colors.outline)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("MASTER", fontWeight = FontWeight.Bold, color = colors.secondary)
                        Text("${(state.masterVolume * 100).toInt()}%", fontWeight = FontWeight.Bold)
                    }
                    Slider(value = state.masterVolume, onValueChange = vm::setMasterVolume)
                    Box {
                        OutlinedButton(onClick = { presetExpanded = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Aplicar preset de mixagem  ▾") }
                        DropdownMenu(expanded = presetExpanded, onDismissRequest = { presetExpanded = false }) {
                            listOf("Voz em destaque", "Instrumental", "Karaokê", "Bateria isolada").forEach { preset ->
                                DropdownMenuItem(text = { Text(preset) }, onClick = { vm.applyPreset(preset); presetExpanded = false })
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.saveProject() }, modifier = Modifier.weight(1f)) { Text("Salvar projeto") }
                        Button(onClick = { zipExporter.launch("StemMix-faixas.zip") }, modifier = Modifier.weight(1f)) { Text("Exportar faixas") }
                    }
                    Button(onClick = { mixExporter.launch("StemMix-mix-final.wav") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Exportar mixagem final · WAV") }
                    }
                }
            }

            state.stems.forEach { stem ->
                Card(colors = CardDefaults.cardColors(containerColor = colors.surface), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stem.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("${(stem.volume * 100).toInt()}%", color = colors.secondary, fontWeight = FontWeight.Bold)
                        }
                        Slider(value = stem.volume, onValueChange = { vm.setVolume(stem.name, it) })
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(selected = stem.muted, onClick = { vm.toggleMute(stem.name) }, label = { Text(if (stem.muted) "Mudo" else "Som ativo") })
                            FilterChip(selected = state.stems.any { it.muted } && !stem.muted, onClick = { vm.solo(stem.name) }, label = { Text("Solo") })
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { exportName = stem.name; stemExporter.launch("${stem.name}.wav") }) { Text("Exportar") }
                        }
                        var advanced by remember(stem.name) { mutableStateOf(false) }
                        TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Ocultar efeitos" else "Equalizador e efeitos") }
                        if (advanced) {
                            Text("Panorama estéreo", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            Slider(value=stem.pan, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(pan=v) } }, valueRange=-1f..1f)
                            Text("Graves  ${stem.bass.toInt()} dB", style = MaterialTheme.typography.labelSmall)
                            Slider(value=stem.bass, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(bass=v) } }, valueRange=-12f..12f)
                            Text("Médios  ${stem.mid.toInt()} dB", style = MaterialTheme.typography.labelSmall)
                            Slider(value=stem.mid, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(mid=v) } }, valueRange=-12f..12f)
                            Text("Agudos  ${stem.treble.toInt()} dB", style = MaterialTheme.typography.labelSmall)
                            Slider(value=stem.treble, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(treble=v) } }, valueRange=-12f..12f)
                            Text("Reverb  ${(stem.reverb*100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            Slider(value=stem.reverb, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(reverb=v) } }, valueRange=0f..0.5f)
                            Text("Compressão  ${(stem.compression*100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                            Slider(value=stem.compression, onValueChange={ v -> vm.updateStem(stem.name) { it.copy(compression=v) } })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Pico", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            LinearProgressIndicator(progress = { stem.peak }, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Text("${(stem.peak * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Text("Processamento local no aparelho. O modelo de IA é baixado apenas na primeira utilização.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (state.engineInfo.isNotBlank()) Text(state.engineInfo, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
    }
}

private fun formatClock(ms: Long): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
