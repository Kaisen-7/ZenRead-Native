// Adapted from https://github.com/mihonapp/mihon (source-api / core-common)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Diadaptasi untuk lapisan kompatibilitas ekstensi ZenRead; lihat NOTICE.md.

package eu.kanade.tachiyomi.source

/**
 * A factory for creating sources at runtime.
 */
interface SourceFactory {
    /**
     * Create a new copy of the sources
     * @return The created sources
     */
    fun createSources(): List<Source>
}
