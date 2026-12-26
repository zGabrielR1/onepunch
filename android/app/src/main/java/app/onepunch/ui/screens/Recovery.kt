package app.onepunch.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.onepunch.ui.Actions
import app.onepunch.ui.Button
import app.onepunch.ui.Confirm
import app.onepunch.ui.Export
import app.onepunch.ui.Glyph
import app.onepunch.ui.Icon
import app.onepunch.ui.Kind
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Type
import app.onepunch.ui.rememberExporter

private fun part(name: String) = when {
    "session" in name -> "o treino em andamento"
    "raft" in name -> "o rascunho de rotina"
    else -> "as rotinas e o histórico"
}

/** Nothing is written over unreadable data. The user decides when to go on without it. */
@Composable
fun Recovery() {
    val app = LocalApp.current
    var asking by remember { mutableStateOf(false) }
    val save = rememberExporter()
    val parts = app.state.unreadable.map(::part).distinct().joinToString(" e ")
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding()) {
        Column(Modifier.padding(start = 20.dp, top = 48.dp, end = 20.dp, bottom = 40.dp).widthIn(max = 700.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Glyph.ALERT, size = 32.dp)
            Text("Uma parte dos seus dados não pôde ser lida", Modifier.semantics { heading() }, style = Type.h1)
            Text("O app não conseguiu ler $parts. Nada foi apagado nem alterado: o original continua guardado neste aparelho.")
            Text("Salve uma cópia antes de continuar. Ela serve para tentar recuperar os dados depois.")
            Actions {
                Button("Salvar os dados originais", kind = Kind.PRIMARY, icon = Glyph.DOWNLOAD) { save(Export.ORIGINALS) }
                Button("Tentar de novo") { app.attempt { app.store.readAgain() } }
                Button("Continuar sem essa parte", kind = Kind.TEXT) { asking = true }
            }
            app.notice?.let { Text(it.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.strong) }
        }
    }
    if (asking) Confirm(
        "Continuar sem essa parte?",
        "O app abre sem $parts. O original fica guardado neste aparelho e ainda pode ser salvo em Ajustes.",
        "Continuar",
        { asking = false },
    ) { app.attempt { app.store.setUnreadableAside() } }
}
