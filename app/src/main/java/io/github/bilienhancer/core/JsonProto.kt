package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONObject

/** What the JSON value of a [JsonField] becomes on the wire. An array of texts or objects gives one field per element. */
internal sealed interface JsonKind {
    data object Text : JsonKind

    /**
     * A link to a season or an episode, made to open the detail page. The vertical player cannot load a restricted one,
     * and this app does not know the links of the Southeast Asia app.
     */
    data object Page : JsonKind

    /** int32, int64, enum and bool. */
    data object Varint : JsonKind

    data object Real : JsonKind

    data class Nested(val fields: List<JsonField>) : JsonKind

    /** A `map<string, string>` given as a JSON object. */
    data object TextMap : JsonKind
}

/** Field [number] of a message, filled from [key] of a JSON object. */
internal class JsonField(val number: Int, val key: String, val kind: JsonKind = JsonKind.Text)

internal fun jsonMessage(json: JSONObject, fields: List<JsonField>): ByteArray = ProtoMessage.build { it.writeJson(json, fields) }

/** Writes what [json] has of [fields]. Missing, mistyped and default values are left out, as proto3 does. */
internal fun ProtoMessage.writeJson(json: JSONObject, fields: List<JsonField>) {
    for (field in fields) {
        when (val value = json.opt(field.key)) {
            is JSONArray -> for (i in 0 until value.length()) writeValue(field, value.opt(i))
            else -> writeValue(field, value)
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

private fun ProtoMessage.writeValue(field: JsonField, value: Any?) {
    when (val kind = field.kind) {
        JsonKind.Text -> if ((value is String && value.isNotEmpty()) || value is Number) addString(field.number, value.toString())
        JsonKind.Page -> if (value is String && value.isNotEmpty()) {
            val page = value.replace("bstar://bangumi/season/", "https://www.bilibili.com/bangumi/play/ss")
            addString(field.number, page.replace("story_mode=1", "story_mode=0"))
        }
        JsonKind.Varint -> {
            val number = when (value) {
                is Number -> value.toLong()
                is Boolean -> if (value) 1L else 0L
                is String -> value.toLongOrNull() ?: 0L
                else -> 0L
            }
            if (number != 0L) setVarint(field.number, number)
        }
        JsonKind.Real -> (value as? Number)?.toDouble()?.takeIf { it != 0.0 }?.let { setDouble(field.number, it) }
        is JsonKind.Nested -> (value as? JSONObject)?.let { addMessage(field.number, jsonMessage(it, kind.fields)) }
        JsonKind.TextMap -> (value as? JSONObject)?.let { map ->
            for (key in map.keys()) {
                addMessage(field.number, ProtoMessage.build { it.addString(1, key); it.addString(2, map.optString(key)) })
            }
        }
    }
}
