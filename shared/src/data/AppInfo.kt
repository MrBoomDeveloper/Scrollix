package com.mrboomdev.scrollix.data

import com.mrboomdev.scrollix.generated.BuildConfig

/**
 * Facts about this build that Settings → About shows.
 *
 * [version] and [versionCode] come from `app.properties` at the project root,
 * which is also what the Android package declares, so every platform names the
 * same build the same way.
 */
object AppInfo {
    val version: String = BuildConfig.APP_VERSION_NAME
    val versionCode: Int = BuildConfig.APP_VERSION_CODE

    /** The version as it is shown to a person, such as `0.1.3 (4)`. */
    val displayVersion: String
        get() = if (versionCode > 0) "$version ($versionCode)" else version

    const val sourceUrl: String = "https://github.com/MrBoomDeveloper/Scrollix"
    const val dependenciesUrl: String = "$sourceUrl/blob/master/libs.versions.toml"

    /**
     * Core open-source components shown in the licenses dialog. Only the ones
     * with a known license are listed; the full pinned dependency list lives in
     * `libs.versions.toml`, which the dialog links to.
     */
    val thirdPartyComponents: List<ThirdPartyComponent> = listOf(
        ThirdPartyComponent("Kotlin and kotlinx libraries", "Apache-2.0"),
        ThirdPartyComponent("Compose Multiplatform", "Apache-2.0"),
        ThirdPartyComponent("Jetpack Compose and Material 3", "Apache-2.0"),
        ThirdPartyComponent("AndroidX Lifecycle, Room, SQLite and Navigation", "Apache-2.0"),
        ThirdPartyComponent("TDLib", "Boost Software License 1.0"),
        ThirdPartyComponent("OkHttp", "Apache-2.0"),
        ThirdPartyComponent("Lottie", "Apache-2.0"),
        ThirdPartyComponent("ZXing core", "Apache-2.0"),
        ThirdPartyComponent("Haze", "Apache-2.0"),
        ThirdPartyComponent("Google Material Symbols", "Apache-2.0")
    )
}

/** One third-party dependency listed on the About page. */
data class ThirdPartyComponent(
    val name: String,
    val license: String
)
