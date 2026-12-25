// Adapted from https://github.com/mihonapp/mihon (core-common util)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0

package eu.kanade.tachiyomi.util

import eu.kanade.tachiyomi.network.networkJson
import kotlinx.serialization.json.Json
import okhttp3.Response

/** Parse body JSON respons; cerminan helper di paket network untuk ekstensi lama. */
inline fun <reified T> Response.parseAs(): T =
    body!!.use { networkJson.decodeFromString<T>(it.string()) }

inline fun <reified T> Response.parseAs(json: Json): T =
    body!!.use { json.decodeFromString<T>(it.string()) }

inline fun <reified T> String.parseAs(): T = networkJson.decodeFromString(this)

inline fun <reified T> String.parseAs(json: Json): T = json.decodeFromString(this)
