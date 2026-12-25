// Adapted from https://github.com/mihonapp/mihon (source-api / core-common)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Diadaptasi untuk lapisan kompatibilitas ekstensi ZenRead; lihat NOTICE.md.

package eu.kanade.tachiyomi.network

interface ProgressListener {
    fun update(bytesRead: Long, contentLength: Long, done: Boolean)
}
