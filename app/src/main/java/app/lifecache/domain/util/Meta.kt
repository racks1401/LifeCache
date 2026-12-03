package app.lifecache.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Small helpers for the flat key/value metadata stored as JSON on each signal. */
object Meta {
    private val json = Json { ignoreUnknownKeys = true }

    fun of(vararg pairs: Pair<String, Any?>): String {
        val map = pairs.filter { it.second != null }.associate { (k, v) ->
            k to when (v) {
                is Number -> JsonPrimitive(v)
                is Boolean -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            }
        }
        return JsonObject(map.toSortedMap()).toString()
    }

    fun read(metaJson: String): Map<String, String> = try {
        json.parseToJsonElement(metaJson).let { it as? JsonObject }
            ?.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() } ?: emptyMap()
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }
}
