package app.onepunch.ui.screens

import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.onepunch.BuildConfig
import app.onepunch.OnepunchApp
import app.onepunch.R
import app.onepunch.data.Settings
import app.onepunch.domain.BackupFile
import app.onepunch.domain.Bars
import app.onepunch.domain.Gear
import app.onepunch.domain.PLATES
import app.onepunch.domain.Plate
import app.onepunch.domain.RestorePlan
import app.onepunch.domain.ago
import app.onepunch.domain.hourLabel
import app.onepunch.domain.inputText
import app.onepunch.domain.parseWeight
import app.onepunch.domain.plural
import app.onepunch.ui.Actions
import app.onepunch.ui.Button
import app.onepunch.ui.Callout
import app.onepunch.ui.Confirm
import app.onepunch.ui.CountField
import app.onepunch.ui.Export
import app.onepunch.ui.Glyph
import app.onepunch.ui.Grid
import app.onepunch.ui.Header
import app.onepunch.ui.Hint
import app.onepunch.ui.Kind
import app.onepunch.ui.LocalApp
import app.onepunch.ui.Page
import app.onepunch.ui.Palette
import app.onepunch.ui.Problem
import app.onepunch.ui.RADIUS
import app.onepunch.ui.Section
import app.onepunch.ui.Sheet
import app.onepunch.ui.TEXT_EDGE
import app.onepunch.ui.TextField
import app.onepunch.ui.Toggle
import app.onepunch.ui.Type
import app.onepunch.ui.outdent
import app.onepunch.ui.outline
import app.onepunch.ui.rememberExporter
import app.onepunch.ui.rememberImporter

@Composable
fun SettingsScreen() = Page("Ajustes") {
    val app = LocalApp.current
    val settings = app.settings
    fun set(change: (Settings) -> Settings) = app.store.setSettings(change)
    Header("Ajustes", back = true)
    GearSection(settings.gear) { change -> set { it.copy(gear = change(it.gear)) } }
    Section("Durante o treino") {
        val rest = (LocalContext.current.applicationContext as OnepunchApp).rest
        Toggle("Som no fim do descanso", settings.sound, detail = "Segue o volume das notificações") { on ->
            set { it.copy(sound = on) }
            if (on) rest.ring(Settings(sound = true, vibrate = false))
        }
        Toggle("Vibrar no fim do descanso", settings.vibrate) { on ->
            set { it.copy(vibrate = on) }
            if (on) rest.ring(Settings(sound = false, vibrate = true))
        }
        Toggle("Manter a tela ligada", settings.keepAwake, detail = "Só na tela do treino") { on -> set { it.copy(keepAwake = on) } }
        Alerts(rest::allowed)
    }
    Sync(settings, ::set)
    Backup()
    About()
}

@Composable
private fun ColumnScope.GearSection(gear: Gear, onChange: ((Gear) -> Gear) -> Unit) = Section("Barras e anilhas") {
    Hint("Use o que existe na sua academia. O app desenha a barra com essas anilhas.")
    fun bars(change: (Bars) -> Bars) = onChange { it.copy(bars = change(it.bars)) }
    Grid(3, 150.dp, gap = 14.dp, rowGap = 0.dp) { i ->
        when (i) {
            0 -> BarField("Barra reta (kg)", gear.bars.barbell) { kg -> bars { it.copy(barbell = kg) } }
            1 -> BarField("Barra W (kg)", gear.bars.ez) { kg -> bars { it.copy(ez = kg) } }
            else -> BarField("Barra do Smith (kg)", gear.bars.smith) { kg -> bars { it.copy(smith = kg) } }
        }
    }
    Grid(PLATES.size, 76.dp, Modifier.padding(top = 20.dp)) { i ->
        val plate = PLATES[i]
        PlateChoice(plate, plate.kg in gear.plates) { on ->
            onChange { own -> own.copy(plates = PLATES.map(Plate::kg).filter { if (it == plate.kg) on else it in own.plates }) }
        }
    }
}

@Composable
private fun BarField(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf(inputText(value)) }
    fun read(typed: String) = parseWeight(typed)?.takeIf { it <= 100 }
    CountField(label, text, decimal = true, problem = if (read(text) == null) "Use um peso de 0 a 100." else null) { typed ->
        text = typed
        read(typed)?.let(onChange)
    }
}

@Composable
private fun PlateChoice(plate: Plate, on: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(RADIUS)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) Palette.raised else Color.Transparent)
            .outline(if (on) Palette.steel else Palette.line, shape)
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.height(52.dp).alpha(if (on) 1f else 0.3f), contentAlignment = Alignment.Center) {
            Box(Modifier.size(11.dp, (52 * plate.height / 100).dp).background(Color(plate.color), RoundedCornerShape(2.dp)))
        }
        Text(
            "${inputText(plate.kg)}\u00a0kg",
            // The same height either way, or the boxes would jump.
            style = if (on) Type.strong else Type.body.copy(lineHeight = Type.strong.lineHeight),
            color = if (on) Palette.chalk else Palette.muted,
            textDecoration = if (on) null else TextDecoration.LineThrough,
        )
    }
}

/** Without notifications, a rest that ends in the background says nothing. */
@Composable
private fun Alerts(allowed: () -> Boolean) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(allowed()) }
    val system = rememberLauncherForActivityResult(StartActivityForResult()) { on = allowed() }
    if (!on) Callout(Modifier.padding(top = 12.dp)) {
        Text("Os avisos estão desligados. Com a tela apagada ou em outro app, você não saberá que o descanso acabou.")
        Button("Abrir os avisos do app") {
            system.launch(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
}

@Composable
private fun Sync(settings: Settings, set: ((Settings) -> Settings) -> Unit) = Section("Sincronização") {
    val app = LocalApp.current
    val state = app.state
    Hint("Leva rotinas, exercícios criados e treinos concluídos para o seu servidor. O treino em andamento fica só neste aparelho.")
    TextField("Endereço do servidor", settings.server, hint = "Por exemplo, 192.168.0.10:8097", max = 200, keyboard = KeyboardType.Uri) { typed ->
        set { it.copy(server = typed.trim()) }
    }
    val at = state.workspace.lastSyncedAt
    Text(if (at == null) "Ainda não sincronizado neste aparelho." else "Última vez: ${ago(at)}, às ${hourLabel(at)}.", Modifier.padding(top = 14.dp))
    state.syncError?.let { Problem(it, Modifier.padding(top = 8.dp), urgent = true) }
    Actions(Modifier.padding(top = 12.dp, bottom = 16.dp)) {
        Button(if (state.syncing) "Sincronizando…" else "Sincronizar agora", icon = Glyph.SYNC, enabled = !state.syncing && settings.server.isNotEmpty(), onClick = app::sync)
    }
    Toggle("Sincronizar sozinho", settings.autoSync, detail = "Ao abrir o app e ao salvar um treino") { on -> set { it.copy(autoSync = on) } }
}

@Composable
private fun Backup() = Section("Backup") {
    val app = LocalApp.current
    val state = app.state
    var preview by remember { mutableStateOf<Pair<BackupFile, RestorePlan>?>(null) }
    val save = rememberExporter()
    val pick = rememberImporter { preview = app.store.previewRestore(it) }
    Hint("Um arquivo com tudo: rotinas, histórico, treino em andamento e rascunho. Ele não é criptografado, então guarde em um lugar seu.")
    Actions(Modifier.padding(top = 16.dp)) {
        Button("Salvar backup", icon = Glyph.DOWNLOAD) { save(Export.BACKUP) }
        Button("Restaurar backup", icon = Glyph.UPLOAD, onClick = pick)
    }
    if (state.hasSafetyCopy) Button("Salvar a cópia de antes da última restauração", Modifier.outdent(start = TEXT_EDGE), kind = Kind.TEXT, icon = Glyph.DOWNLOAD) { save(Export.SAFETY) }
    if (state.hasSetAside) Button("Salvar os dados que não puderam ser lidos", Modifier.outdent(start = TEXT_EDGE), kind = Kind.TEXT, icon = Glyph.DOWNLOAD) { save(Export.ORIGINALS) }
    preview?.let { (backup, plan) ->
        Confirm("Restaurar este backup?", plan.describe(), "Restaurar", { preview = null }) {
            app.attempt("Backup restaurado. O estado anterior ficou guardado.") { app.store.restore(backup) }
        }
    }
}

private fun RestorePlan.describe(): String {
    fun count(number: Int, one: String, many: String) = if (number == 0) null else plural(number, one, many)
    val lines = listOfNotNull(
        count(workoutsAdded, "treino novo", "treinos novos"),
        count(routinesAdded, "rotina nova", "rotinas novas"),
        count(routinesUpdated, "rotina atualizada", "rotinas atualizadas"),
        count(routinesCopied, "rotina guardada como cópia", "rotinas guardadas como cópia"),
        count(exercisesAdded, "exercício criado", "exercícios criados"),
        "o treino em andamento".takeIf { active != null },
        "o rascunho de rotina".takeIf { draft != null },
    )
    val kept = listOfNotNull("o treino em andamento".takeIf { activeKept }, "o rascunho".takeIf { draftKept })
    return listOfNotNull(
        if (lines.isEmpty()) "Tudo o que está no arquivo já existe aqui." else "Vai entrar: ${lines.joinToString()}.",
        if (kept.isEmpty()) null else "Continua o deste aparelho: ${kept.joinToString(" e ")}.",
        "Nada daqui é apagado, e o estado atual fica guardado em uma cópia.",
    ).joinToString(" ")
}

@Composable
private fun About() = Section("Sobre") {
    val licenses = LocalApp.current.gym.licenses
    var open by remember { mutableStateOf(false) }
    Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}")
    Hint("Funciona sem internet e sem conta. Os números vêm só do que você registra.")
    Button("Licenças de código aberto", Modifier.padding(top = 4.dp).outdent(start = TEXT_EDGE), kind = Kind.TEXT) { open = true }
    if (open) Sheet("Licenças", { open = false }, tall = true) {
        // Long, so it is drawn a paragraph at a time.
        LazyColumn { items(licenses.split("\n\n")) { Text(it, Modifier.padding(bottom = 12.dp), style = Type.small) } }
    }
}
