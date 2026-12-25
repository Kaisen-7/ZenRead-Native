// Adapted from https://github.com/mihonapp/mihon (source-api / core-common)
// Copyright The Mihon/Tachiyomi contributors, Apache License 2.0
// Diadaptasi untuk lapisan kompatibilitas ekstensi ZenRead; lihat NOTICE.md.

package eu.kanade.tachiyomi.source.model

import androidx.compose.runtime.Stable

@Stable
data class FilterList(val list: List<Filter<*>>) : List<Filter<*>> by list {

    constructor(vararg fs: Filter<*>) : this(if (fs.isNotEmpty()) fs.asList() else emptyList())

    override fun equals(other: Any?): Boolean {
        return false
    }

    override fun hashCode(): Int {
        return list.hashCode()
    }
}
