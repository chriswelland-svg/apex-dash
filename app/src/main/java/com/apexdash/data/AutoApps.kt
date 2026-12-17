package com.apexdash.data

import kotlinx.serialization.Serializable

/** An app on the head unit that can be opened. [component] is how Android knows its icon on the home screen. */
data class InstalledApp(val component: String, val name: String) {
    val pkg: String get() = component.substringBefore('/')
}

/**
 * Android Auto, by way of the head unit's own app: it already has the phone, so Apex opens it and floats a
 * strip with your G and speed on top. Apex changes nothing about the other app.
 */
@Serializable
data class AutoApp(
    /** The app to open, and its name, once it's been picked. */
    val component: String? = null,
    val name: String? = null,
    val strip: StripSize = StripSize.NORMAL,
    /** The strip needs Android's permission to show over other apps, which is only brought up once. */
    val asked: Boolean = false,
    /** Where the strip sits: how far across and down the room it has, from 0 to 1. */
    val x: Float = 0.5f,
    val y: Float = 0f,
)

enum class StripSize { NORMAL, LARGE, OFF }

object AutoApps {
    /** What head units call theirs. Most are one of a few makers' apps under various names. */
    private val names = Regex("android ?auto|car ?play|carauto|auto ?kit|auto ?link|z-?link|t-?link|car ?link|phone ?link|speed ?play|easy ?conn|head ?unit|hicar", RegexOption.IGNORE_CASE)
    private val packages = Regex("zjinnova|zlink|tlink|carplay|androidauto|projection|phonemirror|autokit|easyconn|headunit", RegexOption.IGNORE_CASE)

    fun isLikely(app: InstalledApp): Boolean = names.containsMatchIn(app.name) || packages.containsMatchIn(app.pkg)

    /** The ones that look like Android Auto first, then the rest, each by name. [self] is left out. */
    fun order(apps: List<InstalledApp>, self: String): List<InstalledApp> =
        apps.filter { it.pkg != self }.distinctBy { it.component }.sortedWith(compareBy({ !isLikely(it) }, { it.name.lowercase() }))
}
