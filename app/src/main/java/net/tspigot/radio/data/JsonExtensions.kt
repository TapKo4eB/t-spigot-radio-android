package net.tspigot.radio.data

import org.json.JSONObject

internal fun JSONObject.optNonEmptyString(key: String): String? {
    if (isNull(key)) return null
    return optString(key, "").ifEmpty { null }
}

internal fun JSONObject.optNonBlankString(key: String): String? {
    if (isNull(key)) return null
    return optString(key, "").takeIf { it.isNotBlank() }
}

internal fun JSONObject.optIntOrNull(key: String): Int? {
    if (isNull(key)) return null
    val value = opt(key) ?: return null
    return when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }
}

internal fun JSONObject.optLongOrNull(key: String): Long? {
    if (isNull(key)) return null
    val value = opt(key) ?: return null
    return when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }
}

internal fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (isNull(key)) return null
    val value = opt(key) ?: return null
    val parsed = when (value) {
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull()
        else -> null
    }
    return parsed?.takeIf { it.isFinite() }
}
