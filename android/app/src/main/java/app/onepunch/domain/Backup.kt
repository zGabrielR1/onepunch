package app.onepunch.domain

import org.json.JSONObject

const val MAX_BYTES = 8 * 1024 * 1024
private const val MAX_ROUTINES = 500
private const val MAX_OWN_EXERCISES = 500
private const val MAX_WORKOUTS = 10_000
private const val MAX_WORKOUT_SETS = 1000

data class BackupFile(val workspace: Workspace, val active: Active?, val draft: Draft?, val exportedAt: Long)

fun writeBackup(workspace: Workspace, active: Active?, draft: Draft?, now: Long): String {
    val text = JSONObject()
        .put("format", "onepunch.backup")
        .put("version", 2)
        .put("exportedAt", now)
        .put("workspace", workspace.json().put("active", active?.json() ?: JSONObject.NULL))
        .put("routineDraft", draft?.json() ?: JSONObject.NULL)
        .toString(2)
    must(text.toByteArray().size <= MAX_BYTES, "Os dados passam do limite de 8 MB de um backup.")
    return text
}

private fun must(ok: Boolean, message: String) {
    if (!ok) throw Refusal(message)
}

private fun unique(ids: List<String>) = ids.all { it.length in 1..100 } && ids.distinct().size == ids.size

/** Reads a file the user chose. Anything doubtful rejects the whole file. */
fun readBackup(text: String, builtInIds: Set<String>): BackupFile {
    must(text.toByteArray().size <= MAX_BYTES, "O arquivo passa do limite de 8 MB.")
    val root = try {
        readJson(text)
    } catch (_: UnreadableData) {
        throw Refusal("Este arquivo não é um backup do app.")
    }
    val format = root.opt("format")
    must(
        format != "onepunch.recovery",
        "Este é um arquivo de recuperação, com dados que não puderam ser lidos. Ele não pode ser restaurado direto.",
    )
    must(format == "onepunch.backup", "Este arquivo não é um backup do app.")
    val version = (root.opt("version") as? Number)?.toDouble()
    must(version == 1.0 || version == 2.0, "Este backup é de uma versão mais nova do app.")
    val exportedAt = (root.opt("exportedAt") as? Number)?.toLong() ?: 0
    must(exportedAt > 0, "A data do backup é inválida.")
    val content = root.opt("workspace") as? JSONObject
    must(content != null && content.has("active") && root.has("routineDraft"), "O backup está incompleto.")

    val backup = try {
        val (workspace, active) = if (version == 1.0) readVersion1(content!!) else readWorkspace(content!!) to content.active()
        val draft = root.opt("routineDraft").takeUnless { it == JSONObject.NULL }
            ?.let { readDraft(it as? JSONObject ?: throw UnreadableData("rascunho")) }
        BackupFile(workspace, active, draft, exportedAt)
    } catch (error: UnreadableData) {
        throw Refusal("O backup está danificado. ${error.message}")
    }
    validate(backup, builtInIds)
    return backup
}

private fun validate(backup: BackupFile, builtInIds: Set<String>) {
    val (routines, workouts, exercises) = backup.workspace
    val (active, draft) = backup.active to backup.draft?.draft
    must(
        routines.size <= MAX_ROUTINES && workouts.size <= MAX_WORKOUTS && exercises.size <= MAX_OWN_EXERCISES,
        "O backup tem registros demais.",
    )
    val identified = unique(routines.map(Routine::id)) && unique(workouts.map(Workout::id)) &&
        unique(exercises.map(OwnExercise::id)) &&
        routines.all { routine -> unique(routine.exercises.map(Spec::exerciseId)) } &&
        workouts.all { workout -> unique(workout.sets.map(DoneSet::id)) } &&
        (active == null || unique(active.exercises.map(Spec::exerciseId)) && unique(active.sets.map(OpenSet::id)))
    must(identified, "O backup está danificado: há registros repetidos ou sem identificação.")

    val known = builtInIds + exercises.map(OwnExercise::id)
    val used = routines.flatMap(Routine::exercises).map(Spec::exerciseId) +
        workouts.flatMap(Workout::sets).map(DoneSet::exerciseId) +
        active?.exercises.orEmpty().map(Spec::exerciseId) + active?.sets.orEmpty().map(OpenSet::exerciseId) +
        draft?.exercises.orEmpty().map(Spec::exerciseId)
    must(known.containsAll(used), "O backup usa exercícios que esta versão do app não conhece.")
    must(routines.all { it.problem() == null }, "O backup tem uma rotina inválida.")
    must(
        workouts.all {
            it.title.isNotBlank() && it.endedAt >= it.startedAt && it.note.length <= MAX_WORKOUT_NOTE &&
                it.sets.size in 1..MAX_WORKOUT_SETS
        },
        "O backup tem um treino concluído inválido.",
    )
    must(
        active == null || active.sets.size <= MAX_WORKOUT_SETS && active.note.length <= MAX_WORKOUT_NOTE &&
            workouts.none { it.id == active.id } && active.sets.all { active.spec(it.exerciseId) != null },
        "O treino em andamento do backup é inválido.",
    )
    must(draft == null || draft.note.length <= MAX_NOTE, "O rascunho do backup é inválido.")
}
