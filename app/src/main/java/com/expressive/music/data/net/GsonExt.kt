package com.expressive.music.data.net

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

/** Небольшие помощники для Gson-моделей без ручного приведения типов. */
fun JsonObject.gstr(key: String): String? =
    (this[key] as? JsonPrimitive)?.asString

fun JsonObject.glong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.let { runCatching { it.asLong }.getOrNull() }

fun JsonObject.gint(key: String): Int? =
    (this[key] as? JsonPrimitive)?.let { runCatching { it.asInt }.getOrNull() }

fun JsonObject.gbool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.let { runCatching { it.asBoolean }.getOrNull() }

fun JsonObject.gobj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.garr(key: String): JsonArray? = this[key] as? JsonArray

fun JsonObject.gstrings(key: String): List<String> {
    val element: JsonElement = this[key] ?: return emptyList()
    return when (element) {
        is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.asString }
        is JsonPrimitive -> listOf(element.asString)
        else -> emptyList()
    }
}

fun JsonArray.gobjects(): List<JsonObject> = filterIsInstance<JsonObject>()