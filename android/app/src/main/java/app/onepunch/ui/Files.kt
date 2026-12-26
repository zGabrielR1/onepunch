package app.onepunch.ui

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.onepunch.BuildConfig
import app.onepunch.data.readUpTo
import app.onepunch.data.textOrNull
import app.onepunch.domain.MAX_BYTES
import app.onepunch.domain.Refusal
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Files the user can take out of the app. */
enum class Export(val file: String, val done: String) {
    BACKUP("backup", "Backup salvo."),
    SAFETY("antes-da-restauracao", "Cópia salva."),
    ORIGINALS("dados-originais", "Dados originais salvos."),
}

private const val NO_FILES = "Este aparelho não tem um app de arquivos."

/** Asks where to put a file and writes it there. */
@Composable
fun rememberExporter(): (Export) -> Unit {
    val app = LocalApp.current
    val files = LocalContext.current.contentResolver
    // The system may close the app while the user picks a folder.
    var kind by rememberSaveable { mutableStateOf(Export.BACKUP) }
    val picker = rememberLauncherForActivityResult(CreateDocument("application/json")) { place ->
        if (place != null) app.attempt(kind.done) {
            val text = when (kind) {
                Export.BACKUP -> app.store.exportBackup()
                Export.SAFETY -> app.store.safetyCopy() ?: throw Refusal("A cópia não existe mais.")
                Export.ORIGINALS -> app.store.exportOriginals()
            }
            files.write(place, text)
        }
    }
    return { wanted ->
        kind = wanted
        try {
            picker.launch("${BuildConfig.BRAND}-${wanted.file}-${LocalDate.now()}.json")
        } catch (_: ActivityNotFoundException) {
            app.notify(NO_FILES)
        }
    }
}

/** Asks for a file and hands over its text. */
@Composable
fun rememberImporter(onText: suspend (String) -> Unit): () -> Unit {
    val app = LocalApp.current
    val files = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(OpenDocument()) { place ->
        if (place != null) app.attempt { onText(files.read(place)) }
    }
    return {
        try {
            // Not only JSON: file apps often do not know the type of a downloaded backup.
            picker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
        } catch (_: ActivityNotFoundException) {
            app.notify(NO_FILES)
        }
    }
}

private suspend fun ContentResolver.write(place: Uri, text: String) = withContext(Dispatchers.IO) {
    try {
        (openOutputStream(place, "wt") ?: throw IOException()).use { it.write(text.toByteArray()) }
    } catch (_: IOException) {
        throw Refusal("Não foi possível salvar o arquivo. Tente outra pasta.")
    } catch (_: SecurityException) {
        throw Refusal("Não foi possível salvar o arquivo. Tente outra pasta.")
    }
}

/** The text of a file the user chose. Letters it cannot read are refused, never replaced. */
private suspend fun ContentResolver.read(place: Uri): String = withContext(Dispatchers.IO) {
    val bytes = try {
        // One byte more than allowed is enough to know that the file is too big.
        (openInputStream(place) ?: throw IOException()).use { it.readUpTo(MAX_BYTES + 1) }
    } catch (_: IOException) {
        throw Refusal("Não foi possível abrir o arquivo.")
    } catch (_: SecurityException) {
        throw Refusal("Não foi possível abrir o arquivo.")
    }
    if (bytes.size > MAX_BYTES) throw Refusal("O arquivo passa do limite de 8 MB.")
    bytes.textOrNull() ?: throw Refusal("Este arquivo não é um backup do app.")
}
