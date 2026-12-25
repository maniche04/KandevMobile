package ca.mslab.forge.data

import androidx.compose.runtime.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

internal fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.flag(key: String) = text(key) == "true"
internal fun JsonObject.obj(key: String) = get(key) as? JsonObject
internal fun JsonObject.rows(key: String) = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
internal fun JsonObject.strings(key: String) = (get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
internal fun JsonObject.countValue(key: String) = text(key)?.toLongOrNull() ?: 0L
internal fun JsonObject.requiredId(key: String = "id") = requireNotNull(text(key)).also {
    require('/' !in it && it != "." && it != "..")
}
internal val JsonObject.runningWork get() = text("state") in setOf("running", "waiting")
internal fun JsonObject.allows(action: String): Boolean {
    val cap = obj("capabilities")?.obj("actions")?.obj(action) ?: return false
    return runningWork && cap.flag("supported") && cap.flag("available")
}

/** Session-local observations. A delayed snapshot must not roll back events received during its fetch. */
internal class BackgroundWork {
    var jobs by mutableStateOf<Map<String, JsonObject>>(emptyMap()); private set
    private var session = ""
    private val retired = mutableSetOf<String>()
    private val oldRuns = mutableSetOf<Pair<String, String>>()
    private var generation = 0
    fun select(id: String) {
        generation++
        session = id
        jobs = emptyMap()
        retired.clear()
        oldRuns.clear()
    }
    suspend fun refresh(api: KandevApi, id: String) {
        val token = ++generation
        val before = jobs
        val snapshot = runCatching { api.resource("task-sessions/$id/background-work").jsonObject.rows("workloads") }
            .getOrElse { currentCoroutineContext().ensureActive(); return }
        if (generation != token || id != session) return
        val ids = snapshot.mapNotNull { it.text("work_id") }.toSet()
        jobs = jobs.filter { (key, value) -> key in ids || value != before[key] || !value.runningWork }
        snapshot.forEach { row ->
            val key = row.text("work_id") ?: return@forEach
            if (jobs[key] == before[key] || jobs[key] == null) update(row)
        }
    }
    fun update(value: JsonObject) {
        val key = value.text("work_id") ?: return
        if (key == "." || key == ".." || '/' in key) return
        if (value.text("session_id")?.let { it != session } == true || key in retired) return
        val old = jobs[key]
        val run = value.text("run_id")
        if (run != null && (key to run) in oldRuns) return
        val same = old != null && old.text("run_id") == run
        if (same && old!!.countValue("revision") > value.countValue("revision")) return
        if (!same) old?.text("run_id")?.let { oldRuns.add(key to it) }
        val removed = value.strings("replaced_work_ids").filter { it != key }
        retired.addAll(removed)
        val next = buildJsonObject {
            if (same && ("output" !in value || old.countValue("output_offset") > value.countValue("output_offset"))) {
                value.forEach { (k,v) -> put(k,v) }
                for (field in listOf("output", "output_offset", "output_truncated")) old[field]?.let { put(field, it) }
            } else value.forEach { (k,v) -> put(k,v) }
        }
        jobs = (jobs - removed.toSet()) + (key to next)
    }
    fun output(chunk: JsonObject) {
        val id = chunk.text("work_id") ?: return
        val job = jobs[id] ?: return
        if (chunk.text("session_id") != session || chunk.text("run_id") != job.text("run_id")) return
        val offset = chunk.countValue("offset")
        val previous = job.countValue("output_offset")
        val bytes = (chunk["chunk"] as? JsonPrimitive)?.contentOrNull?.encodeToByteArray() ?: return
        // The wire offset is the first UTF-8 byte of the chunk, not its end.
        val overlap = if (offset > 0) (previous - offset).coerceAtLeast(0) else 0
        if (overlap >= bytes.size) return
        val part = bytes.decodeToString(overlap.toInt())
        val combined = (job["output"] as? JsonPrimitive)?.contentOrNull.orEmpty() + part
        jobs = jobs + (id to buildJsonObject {
            job.forEach { (k,v) -> put(k,v) }
            put("output", combined.takeLast(65536))
            put("output_offset", (if (offset > 0) offset else previous) + bytes.size)
            put("output_truncated", combined.length > 65536 || offset > previous || chunk.flag("truncated") || job.flag("output_truncated"))
        })
    }
}
