// Adapted from https://github.com/mihonapp/mihon (source-api / core-common)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Diadaptasi untuk lapisan kompatibilitas ekstensi ZenRead; lihat NOTICE.md.

package mihon.core.common.extensions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

val JsonObjectEmpty = JsonObject(emptyMap())

val JsonObjectEmptyBytes = byteArrayOf(0x7B, 0x7D)

val JsonObject.Companion.EMPTY: JsonObject
    inline get() = JsonObjectEmpty

fun JsonObject.toByteArray(): ByteArray = toString().encodeToByteArray()

fun ByteArray.toJsonObject(): JsonObject = Json.decodeFromString<JsonObject>(decodeToString())
