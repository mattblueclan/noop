package com.noop.data

import android.content.Context
import androidx.room.withTransaction
import com.noop.ui.NoopPrefs
import org.json.JSONObject

/**
 * Fork: Target's exercise library, the list behind "Add exercise".
 *
 * Exercises live in upstream's `liftExercise` table (name + primary/secondary muscles). Equipment has no
 * column there, and adding one would mean a schema change in an upstream table, so it is kept in a pref
 * (`target.exerciseEquipment`, JSON of exercise id → [Equipment] token). Exercise ids never change on a
 * rename, so the equipment follows the exercise. Prefs are not in the `.noopbak` backup; a restore keeps
 * the exercises and muscles and falls back to guessing equipment from the name.
 *
 * Upstream ships no catalogue on purpose (a closed list mis-files what it does not know). Target seeds a
 * starter library once per install ([STARTER_LIBRARY]); every entry can be renamed, re-tagged or
 * deleted, and a deleted one never comes back.
 */
object TargetExercises {

    enum class Equipment(val label: String) {
        barbell("Barbell"), dumbbell("Dumbbell"), machine("Machine"), cable("Cable"),
        bodyweight("Bodyweight"), kettlebell("Kettlebell"), band("Band"), other("Other");

        companion object {
            fun fromRaw(raw: String?): Equipment? = entries.firstOrNull { it.name == raw }
        }
    }

    /** The muscle groups the picker filters by. Each [LiftMuscle] belongs to exactly one. */
    enum class Group(val label: String) {
        chest("Chest"), back("Back"), shoulders("Shoulders"), arms("Arms"), legs("Legs"), core("Core");
    }

    fun groupOf(m: LiftMuscle): Group = when (m) {
        LiftMuscle.chest -> Group.chest
        LiftMuscle.lats, LiftMuscle.upperBack, LiftMuscle.traps, LiftMuscle.lowerBack, LiftMuscle.neck -> Group.back
        LiftMuscle.frontDelts, LiftMuscle.sideDelts, LiftMuscle.rearDelts -> Group.shoulders
        LiftMuscle.biceps, LiftMuscle.triceps, LiftMuscle.forearms -> Group.arms
        LiftMuscle.quads, LiftMuscle.hamstrings, LiftMuscle.glutes, LiftMuscle.adductors,
        LiftMuscle.abductors, LiftMuscle.calves -> Group.legs
        LiftMuscle.abs, LiftMuscle.obliques -> Group.core
    }

    fun muscleLabel(m: LiftMuscle): String = when (m) {
        LiftMuscle.chest -> "Chest"
        LiftMuscle.frontDelts -> "Front delts"
        LiftMuscle.sideDelts -> "Side delts"
        LiftMuscle.rearDelts -> "Rear delts"
        LiftMuscle.triceps -> "Triceps"
        LiftMuscle.lats -> "Lats"
        LiftMuscle.upperBack -> "Upper back"
        LiftMuscle.traps -> "Traps"
        LiftMuscle.biceps -> "Biceps"
        LiftMuscle.forearms -> "Forearms"
        LiftMuscle.quads -> "Quads"
        LiftMuscle.hamstrings -> "Hamstrings"
        LiftMuscle.glutes -> "Glutes"
        LiftMuscle.adductors -> "Adductors"
        LiftMuscle.abductors -> "Abductors"
        LiftMuscle.calves -> "Calves"
        LiftMuscle.abs -> "Abs"
        LiftMuscle.obliques -> "Obliques"
        LiftMuscle.lowerBack -> "Lower back"
        LiftMuscle.neck -> "Neck"
    }

    /** A guess from the name, for exercises with no saved equipment ("Dumbbell row" → Dumbbell). */
    fun guessEquipment(name: String): Equipment? {
        val n = name.lowercase()
        return when {
            "dumbbell" in n || n.startsWith("db ") -> Equipment.dumbbell
            "kettlebell" in n -> Equipment.kettlebell
            "cable" in n || "pulldown" in n || "pushdown" in n || "face pull" in n -> Equipment.cable
            "machine" in n || "smith" in n || "pec deck" in n || "leg press" in n || "leg extension" in n ||
                "leg curl" in n -> Equipment.machine
            "band" in n -> Equipment.band
            "barbell" in n || "ez-bar" in n || "ez bar" in n || "deadlift" in n || "bench press" in n ||
                "squat" in n && "goblet" !in n && "split" !in n -> Equipment.barbell
            "push-up" in n || "pull-up" in n || "chin-up" in n || "dip" in n || "plank" in n ||
                "crunch" in n || "sit-up" in n -> Equipment.bodyweight
            else -> null
        }
    }

    /** One library entry: name, primary muscle, secondary muscles, equipment. */
    data class Entry(val name: String, val primary: LiftMuscle?, val secondary: List<LiftMuscle>, val equipment: Equipment?)

    /** "name|primary|secondary,secondary|equipment" — one line per exercise, tokens as in [LiftMuscle]. */
    private val LIBRARY_LINES = """
        Bench press|chest|triceps,frontDelts|barbell
        Incline bench press|chest|frontDelts,triceps|barbell
        Decline bench press|chest|triceps|barbell
        Dumbbell bench press|chest|triceps,frontDelts|dumbbell
        Incline dumbbell press|chest|frontDelts,triceps|dumbbell
        Smith machine bench press|chest|triceps,frontDelts|machine
        Machine chest press|chest|triceps,frontDelts|machine
        Chest fly|chest|frontDelts|dumbbell
        Cable crossover|chest|frontDelts|cable
        Pec deck|chest|frontDelts|machine
        Push-up|chest|triceps,frontDelts|bodyweight
        Dip|chest|triceps,frontDelts|bodyweight
        Pull-up|lats|biceps,upperBack|bodyweight
        Chin-up|lats|biceps|bodyweight
        Lat pulldown|lats|biceps|cable
        Close-grip lat pulldown|lats|biceps|cable
        Straight-arm pulldown|lats||cable
        Barbell row|upperBack|lats,biceps,lowerBack|barbell
        Dumbbell row|lats|upperBack,biceps|dumbbell
        Seated cable row|upperBack|lats,biceps|cable
        T-bar row|upperBack|lats,biceps|barbell
        Chest-supported row|upperBack|lats,rearDelts|machine
        Machine row|upperBack|lats,biceps|machine
        Deadlift|hamstrings|glutes,lowerBack,traps|barbell
        Rack pull|lowerBack|glutes,traps|barbell
        Back extension|lowerBack|glutes,hamstrings|bodyweight
        Good morning|hamstrings|lowerBack,glutes|barbell
        Shrug|traps||dumbbell
        Barbell shrug|traps||barbell
        Face pull|rearDelts|upperBack|cable
        Overhead press|frontDelts|triceps,sideDelts|barbell
        Seated dumbbell press|frontDelts|triceps,sideDelts|dumbbell
        Arnold press|frontDelts|sideDelts,triceps|dumbbell
        Machine shoulder press|frontDelts|triceps|machine
        Landmine press|frontDelts|chest,triceps|barbell
        Lateral raise|sideDelts||dumbbell
        Cable lateral raise|sideDelts||cable
        Front raise|frontDelts||dumbbell
        Upright row|sideDelts|traps|barbell
        Rear delt fly|rearDelts|upperBack|dumbbell
        Reverse pec deck|rearDelts|upperBack|machine
        Barbell curl|biceps|forearms|barbell
        EZ-bar curl|biceps|forearms|barbell
        Dumbbell curl|biceps|forearms|dumbbell
        Hammer curl|biceps|forearms|dumbbell
        Incline dumbbell curl|biceps||dumbbell
        Preacher curl|biceps||barbell
        Concentration curl|biceps||dumbbell
        Cable curl|biceps||cable
        Reverse curl|forearms|biceps|barbell
        Wrist curl|forearms||dumbbell
        Triceps pushdown|triceps||cable
        Overhead triceps extension|triceps||cable
        Skull crusher|triceps||barbell
        Close-grip bench press|triceps|chest|barbell
        Bench dip|triceps||bodyweight
        Dumbbell kickback|triceps||dumbbell
        Squat|quads|glutes,adductors|barbell
        Front squat|quads|glutes|barbell
        Goblet squat|quads|glutes|dumbbell
        Hack squat|quads|glutes|machine
        Leg press|quads|glutes|machine
        Bulgarian split squat|quads|glutes|dumbbell
        Lunge|quads|glutes|dumbbell
        Walking lunge|quads|glutes|dumbbell
        Step-up|quads|glutes|dumbbell
        Leg extension|quads||machine
        Romanian deadlift|hamstrings|glutes,lowerBack|barbell
        Dumbbell Romanian deadlift|hamstrings|glutes|dumbbell
        Lying leg curl|hamstrings||machine
        Seated leg curl|hamstrings||machine
        Sumo deadlift|glutes|adductors,hamstrings|barbell
        Trap bar deadlift|quads|glutes,hamstrings,traps|barbell
        Hip thrust|glutes|hamstrings|barbell
        Glute bridge|glutes|hamstrings|bodyweight
        Cable kickback|glutes||cable
        Hip adduction|adductors||machine
        Hip abduction|abductors||machine
        Calf raise|calves||machine
        Seated calf raise|calves||machine
        Kettlebell swing|glutes|hamstrings,lowerBack|kettlebell
        Farmer's carry|forearms|traps|dumbbell
        Plank|abs|obliques|bodyweight
        Side plank|obliques|abs|bodyweight
        Crunch|abs||bodyweight
        Decline sit-up|abs||bodyweight
        Cable crunch|abs||cable
        Hanging leg raise|abs|obliques|bodyweight
        Ab wheel rollout|abs||other
        Russian twist|obliques|abs|bodyweight
        Pallof press|obliques|abs|cable
    """.trimIndent()

    val STARTER_LIBRARY: List<Entry> = LIBRARY_LINES.lines().filter { it.isNotBlank() }.map { line ->
        val p = line.split("|")
        Entry(
            name = p[0].trim(),
            primary = LiftMuscle.fromRaw(p.getOrNull(1)?.trim()),
            secondary = LiftMuscle.decodeList(p.getOrNull(2)?.trim()),
            equipment = Equipment.fromRaw(p.getOrNull(3)?.trim()),
        )
    }

    // MARK: - Equipment pref

    internal const val PREF_EQUIPMENT = "target.exerciseEquipment"

    fun equipmentMap(context: Context): Map<String, Equipment> {
        val raw = NoopPrefs.of(context).getString(PREF_EQUIPMENT, null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().mapNotNull { id -> Equipment.fromRaw(o.optString(id))?.let { id to it } }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun saveEquipmentMap(context: Context, map: Map<String, Equipment>) {
        val o = JSONObject()
        map.forEach { (id, e) -> o.put(id, e.name) }
        NoopPrefs.of(context).edit().putString(PREF_EQUIPMENT, o.toString()).apply()
    }

    fun setEquipment(context: Context, exerciseId: String, equipment: Equipment?) {
        val m = equipmentMap(context).toMutableMap()
        if (equipment == null) m.remove(exerciseId) else m[exerciseId] = equipment
        saveEquipmentMap(context, m)
    }

    // MARK: - Pure helpers (tested)

    /** An exercise as the list shows it. */
    data class Item(
        val id: String,
        val name: String,
        val primary: LiftMuscle?,
        val secondary: List<LiftMuscle>,
        val equipment: Equipment?,
        val lastUsedTs: Long?,
        val setCount: Int,
    ) {
        val group: Group? get() = primary?.let { groupOf(it) }
        val subtitle: String get() = listOfNotNull(primary?.let { muscleLabel(it) }, equipment?.label).joinToString(" · ")
    }

    /**
     * The list for a search and filters: name matches anywhere (every word of the query must appear;
     * punctuation such as the "-" in "Bench Press - Incline" is ignored),
     * then most recently used first, then A–Z.
     */
    fun filter(items: List<Item>, query: String, group: Group?, equipment: Equipment?): List<Item> {
        val words = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return items.filter { item ->
            val n = item.name.lowercase()
            words.all { it in n } && (group == null || item.group == group) && (equipment == null || item.equipment == equipment)
        }.sortedWith(compareByDescending<Item> { it.lastUsedTs ?: Long.MIN_VALUE }.thenBy { it.name.lowercase() })
    }

    /** True when [query] names no existing exercise (case ignored), so the picker offers to create it. */
    fun canCreate(items: List<Item>, query: String): Boolean {
        val q = query.trim()
        return q.isNotEmpty() && items.none { it.name.equals(q, ignoreCase = true) }
    }

    /** What saving a rename does: nothing, a plain rename, or a merge into another exercise that has the name. */
    sealed class RenamePlan {
        object None : RenamePlan()
        data class Rename(val newName: String) : RenamePlan()
        data class Merge(val into: Item) : RenamePlan()
    }

    fun renamePlan(items: List<Item>, self: Item, newName: String): RenamePlan {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == self.name) return RenamePlan.None
        val other = items.firstOrNull { it.id != self.id && it.name.equals(clean, ignoreCase = true) }
        return if (other != null) RenamePlan.Merge(other) else RenamePlan.Rename(clean)
    }
}

/** An exercise name and how many sets were logged under it. */
data class TargetNameCount(val name: String, val count: Int)

/** Database side of the exercise library. Every multi-row change runs in one transaction. */
class TargetExerciseStore(private val context: Context) {
    private val db = WhoopDatabase.get(context)
    private val dao = db.targetLiftDao()
    private fun now() = System.currentTimeMillis() / 1000L

    suspend fun items(deviceId: String): List<TargetExercises.Item> {
        val equip = TargetExercises.equipmentMap(context)
        val counts = dao.setCounts(deviceId).associate { it.name.lowercase() to it.count }
        return dao.exercises(deviceId).map { r ->
            val primary = LiftMuscle.fromRaw(r.primaryMuscle)
            TargetExercises.Item(
                id = r.id, name = r.name, primary = primary,
                secondary = LiftMuscle.decodeList(r.secondaryMuscles).filter { it != primary },
                equipment = equip[r.id] ?: TargetExercises.guessEquipment(r.name),
                lastUsedTs = r.lastUsedTs, setCount = counts[r.name.lowercase()] ?: 0,
            )
        }
    }

    suspend fun routinesUsing(deviceId: String, name: String): List<String> = dao.routinesUsing(deviceId, name)

    /**
     * Seed [TargetExercises.STARTER_LIBRARY] once per install. An exercise already on the list (any case)
     * keeps its name; it only gains muscles or equipment it has none of.
     */
    suspend fun seedLibrary(deviceId: String) {
        val prefs = NoopPrefs.of(context)
        if (prefs.getBoolean(LIBRARY_DONE, false)) return
        val equip = TargetExercises.equipmentMap(context).toMutableMap()
        db.withTransaction {
            val existing = dao.exercises(deviceId).associateBy { it.name.lowercase() }
            val ts = now()
            for (e in TargetExercises.STARTER_LIBRARY) {
                val have = existing[e.name.lowercase()]
                val id = have?.id ?: TargetLift.newId()
                if (have == null) {
                    dao.insertExerciseIfNew(
                        LiftExerciseRow(
                            id = id, deviceId = deviceId, name = e.name, primaryMuscle = e.primary?.name,
                            secondaryMuscles = LiftMuscle.encodeList(e.secondary, e.primary), createdAt = ts,
                        )
                    )
                } else if (have.primaryMuscle == null && e.primary != null) {
                    dao.updateExercise(have.id, have.name, e.primary.name, LiftMuscle.encodeList(e.secondary, e.primary))
                }
                if (e.equipment != null && id !in equip) equip[id] = e.equipment
            }
        }
        val o = JSONObject(); equip.forEach { (id, eq) -> o.put(id, eq.name) }
        prefs.edit().putString(TargetExercises.PREF_EQUIPMENT, o.toString()).putBoolean(LIBRARY_DONE, true).apply()
    }

    /** Add a new exercise (or return the existing one with that name, any case). Returns its name. */
    suspend fun create(
        deviceId: String, name: String, primary: LiftMuscle?, secondary: List<LiftMuscle>, equipment: TargetExercises.Equipment?,
    ): String {
        val clean = name.trim()
        dao.exerciseNamed(deviceId, clean)?.let { return it.name }
        val id = TargetLift.newId()
        dao.insertExerciseIfNew(
            LiftExerciseRow(
                id = id, deviceId = deviceId, name = clean, primaryMuscle = primary?.name,
                secondaryMuscles = LiftMuscle.encodeList(secondary, primary), createdAt = now(),
            )
        )
        TargetExercises.setEquipment(context, id, equipment)
        return clean
    }

    /**
     * Save an exercise's details. A new name is applied EVERYWHERE: the list, every routine and every
     * logged set, so its history and PRs follow it. If another exercise already has that name, the two
     * are merged into that one. Returns the name the exercise ends up with.
     */
    suspend fun save(
        deviceId: String, self: TargetExercises.Item, newName: String,
        primary: LiftMuscle?, secondary: List<LiftMuscle>, equipment: TargetExercises.Equipment?,
    ): String {
        val all = items(deviceId)
        val plan = TargetExercises.renamePlan(all, self, newName)
        val secondaryRaw = LiftMuscle.encodeList(secondary, primary)
        return when (plan) {
            is TargetExercises.RenamePlan.Merge -> {
                val into = plan.into
                db.withTransaction {
                    dao.renameInSets(deviceId, self.name, into.name)
                    dao.renameInRoutines(deviceId, self.name, into.name)
                    dao.deleteExercise(self.id)
                    val lastUsed = listOfNotNull(self.lastUsedTs, into.lastUsedTs).maxOrNull()
                    if (lastUsed != null) dao.touchExercise(deviceId, into.name, lastUsed)
                }
                TargetExercises.setEquipment(context, self.id, null)
                into.name
            }
            is TargetExercises.RenamePlan.Rename -> {
                db.withTransaction {
                    dao.renameInSets(deviceId, self.name, plan.newName)
                    dao.renameInRoutines(deviceId, self.name, plan.newName)
                    dao.updateExercise(self.id, plan.newName, primary?.name, secondaryRaw)
                }
                TargetExercises.setEquipment(context, self.id, equipment)
                plan.newName
            }
            TargetExercises.RenamePlan.None -> {
                dao.updateExercise(self.id, self.name, primary?.name, secondaryRaw)
                TargetExercises.setEquipment(context, self.id, equipment)
                self.name
            }
        }
    }

    /** Remove from the list. Logged sets and routines keep the name, so history is never lost. */
    suspend fun delete(item: TargetExercises.Item) {
        dao.deleteExercise(item.id)
        TargetExercises.setEquipment(context, item.id, null)
    }

    /** The muscles to snapshot onto a set as it is logged (upstream's LiftSetEntity contract). */
    suspend fun musclesFor(deviceId: String, name: String): Pair<String?, String?> =
        dao.exerciseNamed(deviceId, name)?.let { it.primaryMuscle to it.secondaryMuscles } ?: (null to null)

    private companion object {
        const val LIBRARY_DONE = "target.exerciseLibrary.v1"
    }
}
