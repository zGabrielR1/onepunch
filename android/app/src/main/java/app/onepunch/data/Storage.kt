package app.onepunch.data

import app.onepunch.domain.Active
import app.onepunch.domain.Draft
import app.onepunch.domain.UnreadableData
import app.onepunch.domain.Workspace
import app.onepunch.domain.active
import app.onepunch.domain.alreadyFinished
import app.onepunch.domain.json
import app.onepunch.domain.readDraft
import app.onepunch.domain.readJson
import app.onepunch.domain.readVersion1
import app.onepunch.domain.readWorkspace
import app.onepunch.domain.sessionJson
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Base64
import org.json.JSONObject

/** In the order they are written: history before the session it came from. */
enum class Part(val file: String) {
    WORKSPACE("workspace.json"),
    ACTIVE("session.json"),
    DRAFT("draft.json"),
    SETTINGS("settings.json"),
}

data class Saved(
    val workspace: Workspace = Workspace(),
    val active: Active? = null,
    val draft: Draft? = null,
    val settings: Settings = Settings(),
)

/** [unreadable] names what could not be read. Those files are never written over. */
data class Opened(val saved: Saved, val unreadable: Set<String>, val unsaved: Boolean)

/**
 * The files of the app, one per part, so typing a number never rewrites history.
 * [version1] reads what the first version kept in its preferences. It is only
 * read: the original stays there.
 */
class Storage(private val directory: File, private val version1: (String) -> String? = { null }) {
    private val aside = File(directory, "unreadable")
    private val safety = File(directory, "safety.json")
    private fun file(part: Part) = File(directory, part.file)

    /** Until version 1 has moved in, the next start would read it again. */
    private var moving = false

    // ---- Reading

    fun open(): Opened {
        val unreadable = LinkedHashSet<String>()
        fun <T> read(name: String, text: () -> String?, parse: (JSONObject) -> T): T? = try {
            text()?.let { parse(readJson(it)) }
        } catch (_: UnreadableData) {
            unreadable += name
            null
        } catch (_: IOException) {
            unreadable += name
            null
        }
        fun <T> read(part: Part, parse: (JSONObject) -> T) = read(part.file, { file(part).textOrNull() }, parse)

        if (!file(Part.WORKSPACE).exists() && version1(OLD_WORKSPACE) != null) {
            val (workspace, active) = read(OLD_WORKSPACE, { version1(OLD_WORKSPACE) }, ::readVersion1) ?: (Workspace() to null)
            val draft = read(OLD_DRAFT, { version1(OLD_DRAFT) }, ::readDraft)
            val saved = Saved(workspace, active, draft, settings().withOldServer())
            // An unreadable part waits for the user before anything is written.
            if (unreadable.isEmpty()) try {
                moveIn(saved)
            } catch (_: IOException) {
                // The next write tries again.
            }
            return Opened(saved, unreadable, unsaved = moving)
        }
        val saved = Saved(
            workspace = read(Part.WORKSPACE, ::readWorkspace) ?: Workspace(),
            active = read(Part.ACTIVE) { json ->
                if (json.opt("version") != 2) throw UnreadableData("versão dos dados")
                json.active()
            },
            draft = read(Part.DRAFT, ::readDraft),
            settings = settings(),
        )
        // Finishing saves history first and clears the session after. If the app closed
        // in between, the workout is safe and only the second step is missing.
        val finished = saved.active != null && alreadyFinished(saved.workspace, saved.active)
        if (finished) file(Part.ACTIVE).delete()
        return Opened(if (finished) saved.copy(active = null) else saved, unreadable, unsaved = false)
    }

    /** Preferences have safe defaults, so a damaged file is not worth a question. */
    private fun settings(): Settings = try {
        readSettings(file(Part.SETTINGS).textOrNull())
    } catch (_: IOException) {
        Settings()
    } catch (_: UnreadableData) {
        Settings()
    }
    private fun Settings.withOldServer() = if (server.isEmpty()) copy(server = version1(OLD_SERVER).orEmpty()) else this

    /**
     * Copies what version 1 had. The workspace goes last because it marks the move
     * as finished: an interrupted one simply runs again.
     */
    private fun moveIn(saved: Saved) {
        moving = true
        for (part in Part.entries.asReversed()) store(part, saved)
        moving = false
    }

    // ---- Writing

    /** Throws an [IOException] and leaves the old file as it was when it cannot be done. */
    fun write(part: Part, saved: Saved) = if (moving) moveIn(saved) else store(part, saved)

    private fun store(part: Part, saved: Saved) {
        val json = when (part) {
            Part.WORKSPACE -> saved.workspace.json()
            Part.ACTIVE -> saved.active?.let(::sessionJson)
            Part.DRAFT -> saved.draft?.json()
            Part.SETTINGS -> saved.settings.json()
        }
        if (json == null) Files.deleteIfExists(file(part).toPath()) else file(part).replace(json.toString().toByteArray())
    }

    /** The new content is complete on disk before it takes the place of the old one. */
    private fun File.replace(bytes: ByteArray) {
        val new = File(path + ".new")
        try {
            parentFile!!.mkdirs()
            FileOutputStream(new).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(new.toPath(), toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            new.delete()
        }
    }

    fun writeSafetyCopy(text: String) = safety.replace(text.toByteArray())
    fun safetyCopy(): String? = if (safety.exists()) safety.textOrNull() else version1(OLD_SAFETY)
    fun hasSafetyCopy(): Boolean = safety.exists() || version1(OLD_SAFETY) != null

    // ---- What could not be read

    /**
     * Copies unreadable parts to their own folder, unchanged, so the app can start.
     * Each one stays where it was until its copy is safe.
     */
    fun setAside(names: Set<String>, now: Long) {
        for (name in names) {
            val bytes = if (name in OLD_PARTS) version1(name).orEmpty().toByteArray() else File(directory, name).readBytes()
            val copy = File(aside, "$now-${name.removeSuffix(".json")}.json").also { it.replace(bytes) }
            if (!copy.readBytes().contentEquals(bytes)) throw IOException("The copy is not the same")
        }
        // The rest of what version 1 had can move in now, or never when it already did.
        if (names.any { it in OLD_PARTS }) moveIn(open().saved)
        else for (part in Part.entries) if (part.file in names) store(part, Saved())
    }

    fun hasSetAside(): Boolean = !aside.list().isNullOrEmpty()

    /** Everything as it is stored, including what was set aside before. */
    fun recoveryFile(now: Long): String {
        val original = JSONObject()
        fun add(name: String, bytes: ByteArray) {
            val text = bytes.textOrNull()
            if (text != null) original.put(name, text) else original.put("$name (base64)", Base64.getEncoder().encodeToString(bytes))
        }
        val files = listOf(Part.WORKSPACE, Part.ACTIVE, Part.DRAFT).map(::file) + aside.listFiles().orEmpty().sorted()
        for (file in files) if (file.exists()) add(file.relativeTo(directory).invariantSeparatorsPath, file.readBytes())
        for (name in OLD_PARTS) version1(name)?.let { add("version-1/$name", it.toByteArray()) }
        return JSONObject().put("format", "onepunch.recovery").put("version", 2).put("exportedAt", now).put("original", original).toString(2)
    }

    private fun File.textOrNull(): String? = if (exists()) readBytes().textOrNull() ?: throw UnreadableData("arquivo") else null

    private companion object {
        const val OLD_WORKSPACE = "workspace"
        const val OLD_DRAFT = "routineDraft"
        const val OLD_SAFETY = "restoreSafetyBackup"
        const val OLD_SERVER = "server"
        val OLD_PARTS = listOf(OLD_WORKSPACE, OLD_DRAFT)
    }
}

/** null when the bytes are not valid UTF-8, instead of quietly replacing them. */
fun ByteArray.textOrNull(): String? = try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString()
} catch (_: CharacterCodingException) {
    null
}
