package app.onepunch.domain

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

// Reading a stored or received record checks its shape. Anything unexpected stops
// the reading, so half-understood data is never shown or written back.

class UnreadableData(what: String) : Refusal("Dados não reconhecidos ($what).")

private fun check(ok: Boolean, what: String) {
    if (!ok) throw UnreadableData(what)
}

/** Parses exactly one JSON object. Text after it means the file is damaged. */
fun readJson(text: String): JSONObject = try {
    val tokens = JSONTokener(text)
    val value = tokens.nextValue() as? JSONObject
    check(value != null && tokens.nextClean() == '\u0000', "arquivo")
    value!!
} catch (_: JSONException) {
    throw UnreadableData("arquivo")
} catch (_: StackOverflowError) {
    throw UnreadableData("arquivo")
}

/** null when the field is missing or null. */
private operator fun JSONObject.invoke(name: String): Any? = opt(name).takeUnless { it == JSONObject.NULL }

private fun JSONObject.text(name: String, what: String): String = this(name) as? String ?: throw UnreadableData(what)
private fun JSONObject.optionalText(name: String, what: String): String = if (this(name) == null) "" else text(name, what)
private fun JSONObject.identity(name: String, what: String): String = text(name, what).ifEmpty { throw UnreadableData(what) }
private fun JSONObject.reference(name: String, what: String): String? = optionalText(name, what).ifEmpty { null }

private const val MAX_SAFE = 9_007_199_254_740_991L

private fun whole(value: Any?): Long? = when (value) {
    is Int -> value.toLong()
    is Long -> value
    is Number -> value.toDouble().let { number -> number.toLong().takeIf { it.toDouble() == number } }
    else -> null
}?.takeIf { it in -MAX_SAFE..MAX_SAFE }

private fun JSONObject.optionalTime(name: String, what: String): Long? {
    val value = this(name) ?: return null
    return whole(value)?.takeIf { it > 0 } ?: throw UnreadableData(what)
}
private fun JSONObject.time(name: String, what: String): Long = optionalTime(name, what) ?: throw UnreadableData(what)

private fun JSONObject.flag(name: String, what: String): Boolean {
    val value = this(name) ?: return false
    return value as? Boolean ?: throw UnreadableData(what)
}

/** Counts. The first web version sometimes stored them as typed text. */
private fun JSONObject.count(name: String, what: String): Int {
    val value = this(name)
    val number = if (value is String) parseReps(value)?.toLong() else whole(value)
    return number?.takeIf { it in 0..Int.MAX_VALUE }?.toInt() ?: throw UnreadableData(what)
}

/** A load is a number in history and may be typed text in old files. */
private fun number(value: Any?): Double? = when (value) {
    is Number -> value.toDouble() + 0.0 // -0 becomes 0
    is String -> parseWeight(value)
    else -> null
}

internal fun JSONArray.objects(): List<JSONObject> = List(length()) { opt(it) as? JSONObject ?: throw UnreadableData("lista") }
private fun <T> JSONObject.list(name: String, what: String, read: (JSONObject) -> T): List<T> =
    (this(name) as? JSONArray ?: throw UnreadableData(what)).objects().map(read)

fun readSpec(json: JSONObject): Spec = Spec(
    exerciseId = json.identity("exerciseId", "exercício da rotina"),
    sets = json.count("sets", "séries"),
    reps = json.count("reps", "repetições"),
    repsMax = if (json("repsMax") == null) null else json.count("repsMax", "repetições"),
    restSeconds = json.count("restSeconds", "descanso"),
    note = json.optionalText("note", "nota do exercício"),
).tidy()

fun readRoutine(json: JSONObject): Routine = Routine(
    id = json.identity("id", "rotina"),
    name = json.text("name", "nome da rotina"),
    note = json.optionalText("note", "nota da rotina"),
    updatedAt = json.time("updatedAt", "data da rotina"),
    archived = json.flag("archived", "rotina arquivada"),
    exercises = json.list("exercises", "exercícios da rotina", ::readSpec),
)

private fun readExercise(json: JSONObject): OwnExercise = OwnExercise(
    id = json.identity("id", "exercício criado"),
    name = json.identity("name", "nome do exercício"),
    muscle = json.text("muscle", "grupo do exercício").also { check(it in GROUPS, "grupo do exercício") },
    equipment = json.text("equipment", "equipamento do exercício").also { check(it in EQUIPMENT, "equipamento do exercício") },
    description = json.optionalText("description", "descrição do exercício"),
    updatedAt = json.time("updatedAt", "data do exercício"),
    archived = json.flag("archived", "exercício arquivado"),
)

private fun JSONObject.warmup(): Boolean {
    val kind = this("kind")
    check(kind == null || kind == "warmup", "tipo de série")
    return kind != null
}

private fun readDoneSet(json: JSONObject): DoneSet {
    val what = "série concluída"
    val weight = number(json("weight"))
    check(json("done") == true && weight != null && weight >= 0 && weight <= MAX_WEIGHT, what)
    val reps = json.count("reps", what)
    check(reps in 1..MAX_REPS, what)
    return DoneSet(json.identity("id", what), json.identity("exerciseId", what), weight!!, reps, json.warmup())
}

fun readWorkout(json: JSONObject): Workout = Workout(
    id = json.identity("id", "treino"),
    routineId = json.reference("routineId", "rotina do treino"),
    title = json.text("title", "nome do treino"),
    startedAt = json.time("startedAt", "início do treino"),
    endedAt = json.time("endedAt", "fim do treino"),
    updatedAt = json.time("updatedAt", "data do treino"),
    note = json.optionalText("note", "nota do treino"),
    sets = json.list("sets", "séries do treino", ::readDoneSet),
)

/** Kept exactly as typed, half-finished or not. */
private fun JSONObject.typed(name: String, what: String): String = when (val value = this(name)) {
    is String -> value
    is Number -> inputText(value.toDouble())
    else -> throw UnreadableData(what)
}

private fun readOpenSet(json: JSONObject): OpenSet {
    val what = "série em andamento"
    val done = json("done") as? Boolean ?: throw UnreadableData(what)
    return OpenSet(
        id = json.identity("id", what),
        exerciseId = json.identity("exerciseId", what),
        weight = json.typed("weight", "carga em andamento"),
        reps = json.typed("reps", "repetições em andamento"),
        done = done,
        doneAt = json.optionalTime("doneAt", "hora da série").takeIf { done },
        warmup = json.warmup(),
    )
}

fun readActive(json: JSONObject): Active {
    val restUntil = json.optionalTime("restUntil", "descanso")
    val restTotal = if (json("restTotal") == null) 0 else json.count("restTotal", "descanso")
    return Active(
        id = json.identity("id", "treino em andamento"),
        routineId = json.reference("routineId", "rotina em andamento"),
        title = json.text("title", "nome do treino em andamento"),
        startedAt = json.time("startedAt", "início do treino em andamento"),
        note = json.optionalText("note", "nota do treino em andamento"),
        restUntil = restUntil,
        restTotal = restTotal.takeIf { restUntil != null && it > 0 },
        focus = json.reference("focus", "exercício em andamento"),
        exercises = json.list("exercises", "exercícios em andamento", ::readSpec),
        sets = json.list("sets", "séries em andamento", ::readOpenSet),
    )
}

/** The `active` field of a session, a version 1 workspace or a backup. */
internal fun JSONObject.active(): Active? {
    check(has("active"), "treino em andamento")
    val value = this("active") ?: return null
    return readActive(value as? JSONObject ?: throw UnreadableData("treino em andamento"))
}

fun readDraft(json: JSONObject): Draft {
    fun part(name: String) = readRoutine(json(name) as? JSONObject ?: throw UnreadableData("rascunho"))
    val value = Draft(part("original"), part("draft"), json("isNew") as? Boolean ?: throw UnreadableData("rascunho"))
    val ids = value.draft.exercises.map(Spec::exerciseId)
    check(value.original.id == value.draft.id && ids.distinct().size == ids.size, "rascunho")
    return value
}

/** The collections every version has, wherever they came from. */
fun readCollections(json: JSONObject): Workspace = Workspace(
    routines = json.list("routines", "rotinas", ::readRoutine),
    workouts = json.list("workouts", "treinos", ::readWorkout),
    exercises = if (json("exercises") == null) emptyList() else json.list("exercises", "exercícios", ::readExercise),
)

private fun readVersion(json: JSONObject, version: Long): Workspace {
    check(whole(json("version")) == version, "versão dos dados")
    return readCollections(json).copy(lastSyncedAt = json.optionalTime("lastSyncedAt", "data da sincronização"))
}

fun readWorkspace(json: JSONObject): Workspace = readVersion(json, 2)

/** Version 1 kept everything together, with the workout in progress inside. */
fun readVersion1(json: JSONObject): Pair<Workspace, Active?> = readVersion(json, 1) to json.active()

// ---- Writing

private fun <T> List<T>.json(write: (T) -> JSONObject) = JSONArray().also { array -> forEach { array.put(write(it)) } }
private fun JSONObject.putOrNull(name: String, value: Any?): JSONObject = put(name, value ?: JSONObject.NULL)

fun Spec.json(): JSONObject = JSONObject()
    .put("exerciseId", exerciseId).put("sets", sets).put("reps", reps)
    .apply { if (repsMax != null && repsMax > reps) put("repsMax", repsMax) }
    .put("restSeconds", restSeconds)
    .apply { if (note.isNotBlank()) put("note", note) }

fun Routine.json(): JSONObject = JSONObject()
    .put("id", id).put("name", name).put("note", note).put("updatedAt", updatedAt).put("archived", archived)
    .put("exercises", exercises.json(Spec::json))

private fun OwnExercise.json(): JSONObject = JSONObject()
    .put("id", id).put("name", name).put("muscle", muscle).put("equipment", equipment)
    .put("description", description).put("updatedAt", updatedAt).put("archived", archived)

private fun DoneSet.json(): JSONObject = JSONObject()
    .put("id", id).put("exerciseId", exerciseId).put("weight", weight).put("reps", reps).put("done", true)
    .apply { if (warmup) put("kind", "warmup") }

private fun Workout.json(): JSONObject = JSONObject()
    .put("id", id).putOrNull("routineId", routineId).put("title", title)
    .put("startedAt", startedAt).put("endedAt", endedAt).put("updatedAt", updatedAt)
    .put("note", note).put("sets", sets.json(DoneSet::json))

private fun OpenSet.json(): JSONObject = JSONObject()
    .put("id", id).put("exerciseId", exerciseId).put("weight", weight).put("reps", reps).put("done", done)
    .apply {
        if (done && doneAt != null) put("doneAt", doneAt)
        if (warmup) put("kind", "warmup")
    }

fun Active.json(): JSONObject = JSONObject()
    .put("id", id).putOrNull("routineId", routineId).put("title", title).put("startedAt", startedAt)
    .put("note", note).putOrNull("restUntil", restUntil)
    .apply {
        if (restUntil != null && restTotal != null) put("restTotal", restTotal)
        if (focus != null) put("focus", focus)
    }
    .put("exercises", exercises.json(Spec::json)).put("sets", sets.json(OpenSet::json))

/** The session file: a workout in progress, or none. */
fun sessionJson(active: Active?): JSONObject = JSONObject().put("version", 2).putOrNull("active", active?.json())

fun Draft.json(): JSONObject = JSONObject().put("original", original.json()).put("draft", draft.json()).put("isNew", isNew)

/** Only what is synced: never the workout in progress. */
fun Workspace.collections(): JSONObject = JSONObject()
    .put("routines", routines.json(Routine::json))
    .put("workouts", workouts.json(Workout::json))
    .put("exercises", exercises.json(OwnExercise::json))

fun Workspace.json(): JSONObject = collections().put("version", 2).putOrNull("lastSyncedAt", lastSyncedAt)
