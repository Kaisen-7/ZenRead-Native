pluginManagement {
    repositories {
        // Repo Maven lokal (opsional): dipakai saat mesin build tidak bisa
        // mengakses jaringan dari proses Java. Di CI folder ini tidak ada
        // dan Gradle langsung memakai repository berikutnya.
        val localMaven = file("../toolchain/local-maven")
        if (localMaven.isDirectory) {
            maven { url = uri(localMaven) }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val localMaven = file("../toolchain/local-maven")
        if (localMaven.isDirectory) {
            maven { url = uri(localMaven) }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "ZenReadNative"
include(":app")
