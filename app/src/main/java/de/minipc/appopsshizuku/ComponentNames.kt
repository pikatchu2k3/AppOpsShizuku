package de.minipc.appopsshizuku

import android.content.pm.PackageInfo
import android.content.pm.PackageManager

/** Flags, mit denen ein [PackageInfo] alle Komponenten samt Meta-Daten liefert (installierte App oder APK-Datei). */
const val COMPONENT_FLAGS = PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
    PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.GET_META_DATA

private const val REGISTRAR_PREFIX = "com.google.firebase.components:"

/**
 * Klassennamen aller Komponenten (Activity/Service/Receiver/Provider); Firebase-Bausteine stehen zusaetzlich
 * als Registrar in den Meta-Daten des Discovery-Dienstes und werden als Klassenname dazugenommen.
 */
fun PackageInfo.componentNames(): Set<String> {
    val names = mutableSetOf<String>()
    activities?.mapTo(names) { it.name }
    receivers?.mapTo(names) { it.name }
    providers?.mapTo(names) { it.name }
    services?.forEach { s ->
        names.add(s.name)
        s.metaData?.keySet()?.filter { it.startsWith(REGISTRAR_PREFIX) }?.mapTo(names) { it.removePrefix(REGISTRAR_PREFIX) }
    }
    return names
}

/** Wie [componentNames], aber ohne Activities: Tracker-SDKs haengen sich als Service/Receiver/Provider ein. */
fun PackageInfo.backgroundComponentNames(): Set<String> {
    val names = mutableSetOf<String>()
    receivers?.mapTo(names) { it.name }
    providers?.mapTo(names) { it.name }
    services?.forEach { s ->
        names.add(s.name)
        s.metaData?.keySet()?.filter { it.startsWith(REGISTRAR_PREFIX) }?.mapTo(names) { it.removePrefix(REGISTRAR_PREFIX) }
    }
    return names
}

/** Schluessel aller Meta-Daten (App und Komponenten). */
fun PackageInfo.metaDataKeys(): Set<String> {
    val keys = mutableSetOf<String>()
    applicationInfo?.metaData?.keySet()?.let { keys += it }
    activities?.forEach { it.metaData?.keySet()?.let { k -> keys += k } }
    services?.forEach { it.metaData?.keySet()?.let { k -> keys += k } }
    receivers?.forEach { it.metaData?.keySet()?.let { k -> keys += k } }
    providers?.forEach { it.metaData?.keySet()?.let { k -> keys += k } }
    return keys.filterNot { it.startsWith(REGISTRAR_PREFIX) }.toSet()
}
