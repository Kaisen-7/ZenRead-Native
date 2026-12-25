# Lapisan kompatibilitas ekstensi: nama kelas API harus persis sama
# dengan yang ekstensi Tachiyomi/Mihon compile melawan-nya.
-keep class eu.kanade.tachiyomi.** { *; }
-keep class tachiyomi.core.common.** { *; }
-keep class mihon.core.common.** { *; }
-keep class uy.kohesive.injekt.** { *; }
-keep class rx.** { *; }
-dontwarn eu.kanade.tachiyomi.**
