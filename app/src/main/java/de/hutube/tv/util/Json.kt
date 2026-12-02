package de.hutube.tv.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Kleine Helfer, um durch die verschachtelten YouTube-Antworten zu navigieren. */

fun JsonElement?.o(key: String): JsonElement? = (this as? JsonObject)?.get(key)

fun JsonElement?.i(index: Int): JsonElement? = (this as? JsonArray)?.getOrNull(index)

fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

fun JsonElement?.path(vararg keys: String): JsonElement? {
    var cur = this
    for (k in keys) cur = cur.o(k) ?: return null
    return cur
}

fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull

fun JsonElement?.bool(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

/** Text aus "simpleText", "runs" oder "content" (neue ViewModels). */
fun JsonElement?.text(): String {
    if (this == null) return ""
    (this as? JsonPrimitive)?.contentOrNull?.let { return it }
    o("simpleText").str()?.let { return it }
    o("content").str()?.let { return it }
    val runs = o("runs").arr()
    if (runs.isNotEmpty()) return runs.joinToString("") { it.o("text").str() ?: "" }
    return ""
}

/** Tiefensuche: erster Wert unter [key] (in Dokumentreihenfolge). */
fun JsonElement?.findFirst(key: String): JsonElement? {
    when (this) {
        is JsonObject -> {
            this[key]?.let { return it }
            for (v in values) v.findFirst(key)?.let { return it }
        }
        is JsonArray -> for (v in this) v.findFirst(key)?.let { return it }
        else -> {}
    }
    return null
}

/** Alle Werte unter [key], ohne in gefundene Werte hineinzusteigen. */
fun JsonElement?.findAll(key: String, out: MutableList<JsonElement> = mutableListOf()): MutableList<JsonElement> {
    when (this) {
        is JsonObject -> for ((k, v) in this) {
            if (k == key) out += v else v.findAll(key, out)
        }
        is JsonArray -> for (v in this) v.findAll(key, out)
        else -> {}
    }
    return out
}

/** Größtes Bild aus einer "thumbnails"/"sources"-Liste, das nicht größer als [maxWidth] ist. */
fun JsonElement?.bestThumb(maxWidth: Int): String {
    val list = (this.o("thumbnails") ?: this.o("sources") ?: this).arr()
    if (list.isEmpty()) return ""
    val withW = list.map { (it.o("width").str()?.toIntOrNull() ?: 0) to (it.o("url").str() ?: "") }
        .filter { it.second.isNotEmpty() }
    val fitting = withW.filter { it.first in 1..maxWidth }.maxByOrNull { it.first }
    val url = (fitting ?: withW.minByOrNull { if (it.first == 0) Int.MAX_VALUE else it.first } ?: return "").second
    return if (url.startsWith("//")) "https:$url" else url
}

/** "12:34" oder "1:02:03" → Sekunden. */
fun parseDuration(s: String): Long {
    val parts = s.trim().split(":").mapNotNull { it.trim().toLongOrNull() }
    if (parts.isEmpty() || parts.size > 3) return 0
    return parts.fold(0L) { acc, p -> acc * 60 + p }
}

/** Erster Text (simpleText/runs/content) im Baum, der auf [re] passt – z. B. "60 Videos". */
fun JsonElement?.firstTextMatching(re: Regex): String? {
    when (this) {
        is JsonObject -> {
            if (containsKey("runs") || containsKey("simpleText") || this["content"] is JsonPrimitive) {
                val t = text().replace('\u00a0', ' ').trim()
                if (re.matches(t)) return t
            }
            for (v in values) v.firstTextMatching(re)?.let { return it }
        }
        is JsonArray -> for (v in this) v.firstTextMatching(re)?.let { return it }
        else -> {}
    }
    return null
}
