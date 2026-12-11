// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * A split-APK bundle: bundletool `.apks` (splits/..., toc.pb), `.xapk` (manifest.json, OBB expansion files) or `.apkm`
 * (info.json), or a plain zip with base.apk and split_config.*.apk at the root. The app is made of a base APK and parts
 * for the CPU type, the screen density, the languages and optional features. [select] picks the parts a phone needs and
 * [integrity] warns when a needed part is missing.
 */
data class ApkBundle(
    val format: Format,
    val source: File,
    val splits: List<Split>,
    val obbs: List<Obb> = emptyList(),
    val packageName: String? = null,
    val label: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null
) {
    enum class Format { APKS, XAPK, APKM }
    enum class Kind { BASE, FEATURE, ABI, DENSITY, LANGUAGE, OTHER }

    /** [entry] is the name inside the zip. [owner] is "base" or the name of the feature module. */
    data class Split(val entry: String, val name: String, val size: Long, val kind: Kind, val owner: String, val qualifier: String?)

    /** [target] is relative to the root of shared storage, for example "Android/obb/com.foo/main.12.com.foo.obb". */
    data class Obb(val entry: String, val size: Long, val target: String)

    /** What the phone needs: CPU types in order of preference, screen density, and language tags. */
    data class Device(val abis: List<String>, val densityDpi: Int, val languages: List<String>)

    enum class Severity { ERROR, WARN, INFO }
    enum class Problem { NO_ABI, ABI_NOT_SELECTED, NO_DENSITY, NO_LANGUAGE, LANGUAGE_FALLBACK }

    /** One problem with the chosen parts. [have] and [need] are the texts the warning shows (CPU types, languages). */
    data class Issue(val severity: Severity, val problem: Problem, val owner: String, val have: String, val need: String)

    /** Opens the bytes of one entry. Closing the stream closes the zip. */
    fun open(entry: String): InputStream {
        val zip = ZipFile(source)
        val found = zip.getEntry(entry) ?: run {
            zip.close()
            throw IOException("missing $entry")
        }
        return object : FilterInputStream(zip.getInputStream(found)) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    zip.close()
                }
            }
        }
    }

    /**
     * The entries to install on [device]: the base and the feature modules always; of each module the first CPU type the
     * phone can run, the nearest density (the smallest one that is at least the phone's, else the biggest), and the
     * languages the user has set (every language part when none matches). Parts of an unknown kind are kept.
     */
    fun select(device: Device): Set<String> {
        val out = LinkedHashSet<String>()
        val wantAbis = device.abis.map { normAbi(it) }
        val wantLangs = device.languages.map { it.replace('-', '_').lowercase() }.filter { it.isNotEmpty() }
        for ((_, group) in splits.groupBy { it.owner }) {
            group.filter { it.kind == Kind.BASE || it.kind == Kind.FEATURE || it.kind == Kind.OTHER }.forEach { out.add(it.entry) }
            val abis = group.filter { it.kind == Kind.ABI }
            wantAbis.firstNotNullOfOrNull { a -> abis.firstOrNull { normAbi(it.qualifier.orEmpty()) == a } }?.let { out.add(it.entry) }
            bestDensity(group.filter { it.kind == Kind.DENSITY }, device.densityDpi)?.let { out.add(it.entry) }
            val langs = group.filter { it.kind == Kind.LANGUAGE }
            val matched = langs.filter { langMatches(it.qualifier.orEmpty(), wantLangs) }
            (matched.ifEmpty { langs }).forEach { out.add(it.entry) }
        }
        return out
    }

    /**
     * Checks that [selected] has the parts [device] needs. A bundle saved on another phone often holds only that phone's
     * CPU type, density and languages, and an app without its CPU part crashes at start.
     */
    fun integrity(device: Device, selected: Set<String>): List<Issue> {
        val out = ArrayList<Issue>()
        val wantAbis = device.abis.map { normAbi(it) }
        val wantLangs = device.languages.map { it.replace('-', '_').lowercase() }.filter { it.isNotEmpty() }
        for ((owner, group) in splits.groupBy { it.owner }) {
            val head = group.firstOrNull { it.kind == Kind.BASE || it.kind == Kind.FEATURE }
            if (head != null && head.entry !in selected) continue // a feature module that is not being installed
            val abis = group.filter { it.kind == Kind.ABI }
            if (abis.isNotEmpty()) {
                val chosen = abis.filter { it.entry in selected }
                val runnable = chosen.filter { normAbi(it.qualifier.orEmpty()) in wantAbis }
                if (runnable.isEmpty()) {
                    val have = abis.joinToString("/") { it.qualifier.orEmpty().replace('_', '-') }
                    val need = device.abis.firstOrNull().orEmpty()
                    val absent = abis.none { normAbi(it.qualifier.orEmpty()) in wantAbis }
                    out.add(Issue(Severity.ERROR, if (absent) Problem.NO_ABI else Problem.ABI_NOT_SELECTED, owner, have, need))
                }
            }
            val densities = group.filter { it.kind == Kind.DENSITY }
            if (densities.isNotEmpty() && densities.none { it.entry in selected }) {
                out.add(Issue(Severity.WARN, Problem.NO_DENSITY, owner, "", ""))
            }
            val langs = group.filter { it.kind == Kind.LANGUAGE }
            if (langs.isNotEmpty()) {
                val chosen = langs.filter { it.entry in selected }
                if (chosen.isEmpty()) {
                    out.add(Issue(Severity.WARN, Problem.NO_LANGUAGE, owner, "", ""))
                } else if (wantLangs.isNotEmpty() && chosen.none { langMatches(it.qualifier.orEmpty(), wantLangs) }) {
                    out.add(Issue(Severity.INFO, Problem.LANGUAGE_FALLBACK, owner, chosen.joinToString("/") { it.qualifier.orEmpty() }, device.languages.first()))
                }
            }
        }
        return out
    }

    companion object {
        /** The file types the bundle installer opens. */
        val EXTENSIONS = setOf("apks", "xapk", "apkm")

        val ABIS = listOf("arm64_v8a", "armeabi_v7a", "armeabi", "x86_64", "x86", "mips64", "mips", "riscv64")

        val DENSITIES = linkedMapOf(
            "ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240, "xhdpi" to 320,
            "xxhdpi" to 480, "xxxhdpi" to 640, "nodpi" to 0, "anydpi" to 0
        )

        private val LANGUAGE = Regex("^(?:[a-z]{2,3}(?:_r?[A-Za-z]{2,4})?|b\\+[a-z]{2,3}(?:\\+[A-Za-z0-9]+)*)\$")

        fun normAbi(s: String): String = s.lowercase().replace('-', '_')

        fun isBundleName(name: String): Boolean = FileKinds.ext(name) in EXTENSIONS

        fun kindOf(qualifier: String): Kind = when {
            normAbi(qualifier) in ABIS -> Kind.ABI
            qualifier.lowercase() in DENSITIES -> Kind.DENSITY
            LANGUAGE.matches(qualifier) -> Kind.LANGUAGE
            else -> Kind.OTHER
        }

        /** "hi" matches a phone set to "hi-IN"; "b+sr+Latn" is written "sr_Latn". */
        fun langMatches(qualifier: String, wantLangs: List<String>): Boolean {
            val q = qualifier.lowercase().removePrefix("b+").replace('+', '_')
            return wantLangs.any { w -> w == q || w.substringBefore('_') == q.substringBefore('_') }
        }

        /**
         * Sorts one APK by its file name. It knows the names of installed splits (base.apk, split_config.arm64_v8a.apk,
         * split_feature.config.xxhdpi.apk), of XAPK (com.pkg.apk, config.en.apk) and of bundletool (base-master.apk,
         * base-arm64_v8a.apk, feature-master.apk). [baseHint] is the file name an XAPK manifest calls its base.
         */
        fun classify(entry: String, size: Long, packageName: String? = null, baseHint: String? = null): Split {
            val name = entry.substringAfterLast('/')
            val stem = name.removeSuffix(".apk").removeSuffix(".APK")
            fun make(kind: Kind, owner: String, qualifier: String?) = Split(entry, name, size, kind, owner, qualifier)
            if (baseHint != null && name == baseHint) return make(Kind.BASE, "base", null)
            if (stem == "base" || stem == "base-master" || (packageName != null && stem == packageName)) {
                return make(Kind.BASE, "base", null)
            }
            val split = stem.removePrefix("split_")
            if (split.startsWith("config.")) {
                val q = split.removePrefix("config.")
                return make(kindOf(q), "base", q)
            }
            if (split.contains(".config.")) {
                val owner = split.substringBefore(".config.")
                val q = split.substringAfter(".config.")
                return make(kindOf(q), owner, q)
            }
            if (stem.contains('-')) { // bundletool: <module>-<qualifier>
                val owner = stem.substringBefore('-')
                val q = stem.substringAfter('-')
                if (q == "master") return make(if (owner == "base") Kind.BASE else Kind.FEATURE, owner, null)
                val kind = kindOf(q)
                if (kind != Kind.OTHER) return make(kind, owner, q)
            }
            if (stem.startsWith("split_")) return make(Kind.FEATURE, split, null)
            return make(Kind.OTHER, "base", null)
        }

        private fun bestDensity(list: List<Split>, dpi: Int): Split? {
            if (list.isEmpty()) return null
            val sized = list.map { it to (DENSITIES[it.qualifier.orEmpty().lowercase()] ?: 0) }
            val real = sized.filter { it.second > 0 }
            if (real.isEmpty()) return list.first()
            return real.filter { it.second >= dpi }.minByOrNull { it.second }?.first
                ?: real.maxByOrNull { it.second }?.first
        }

        /** Reads the list of parts of a bundle file. Nothing is unpacked. */
        fun read(file: File): ApkBundle {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
                val names = entries.associateBy { it.name }
                fun text(n: String): String? = names[n]?.let { e -> zip.getInputStream(e).bufferedReader().use { it.readText() } }
                val manifest = text("manifest.json")?.let { runCatching { MiniJson.parse(it) as? Map<*, *> }.getOrNull() }
                val info = text("info.json")?.let { runCatching { MiniJson.parse(it) as? Map<*, *> }.getOrNull() }
                val lower = file.name.lowercase()
                val format = when {
                    manifest != null && (manifest["package_name"] != null || manifest["split_apks"] != null) -> Format.XAPK
                    info != null || lower.endsWith(".apkm") -> Format.APKM
                    lower.endsWith(".xapk") -> Format.XAPK
                    else -> Format.APKS
                }
                val pkg = (manifest?.get("package_name") ?: info?.get("pname"))?.toString()
                val label = (manifest?.get("name") ?: info?.get("app_name"))?.toString()
                val versionName = (manifest?.get("version_name") ?: info?.get("release_version"))?.toString()
                val versionCode = (manifest?.get("version_code") ?: info?.get("versioncode"))?.toString()?.toDoubleOrNull()?.toLong()
                // An XAPK says which file is its base: "split_apks": [{"file": "com.foo.apk", "id": "base"}, ...]
                val baseHint = (manifest?.get("split_apks") as? List<*>)?.mapNotNull { it as? Map<*, *> }
                    ?.firstOrNull { it["id"] == "base" }?.get("file")?.toString()?.substringAfterLast('/')
                val apkEntries = entries.filter { it.name.endsWith(".apk", ignoreCase = true) }
                // bundletool also writes whole-app APKs for old phones under standalones/; they are not parts.
                val partEntries = apkEntries.filterNot { it.name.startsWith("standalones/") }.ifEmpty { apkEntries }
                var splits = partEntries.map { classify(it.name, it.size, pkg, baseHint) }
                if (splits.none { it.kind == Kind.BASE }) {
                    val loose = splits.filter { it.kind == Kind.OTHER || it.kind == Kind.FEATURE }
                    if (loose.size == 1 || splits.size == 1) {
                        val chosen = loose.firstOrNull() ?: splits.first()
                        splits = splits.map { if (it === chosen) it.copy(kind = Kind.BASE, owner = "base", qualifier = null) else it }
                    }
                }
                if (splits.isEmpty()) throw IOException("There is no APK inside ${file.name}")
                val obbs = ArrayList<Obb>()
                (manifest?.get("expansions") as? List<*>)?.mapNotNull { it as? Map<*, *> }?.forEach { x ->
                    val f = x["file"]?.toString() ?: return@forEach
                    val e = names[f] ?: return@forEach
                    val target = x["install_path"]?.toString()?.trimStart('/')
                        ?: "Android/obb/${pkg ?: "unknown"}/${f.substringAfterLast('/')}"
                    obbs.add(Obb(f, e.size, target))
                }
                if (obbs.isEmpty() && pkg != null) {
                    entries.filter { it.name.endsWith(".obb", ignoreCase = true) }.forEach { e ->
                        val tail = e.name.substringAfter("Android/obb/", "")
                        obbs.add(Obb(e.name, e.size, if (tail.isNotEmpty()) "Android/obb/$tail" else "Android/obb/$pkg/${e.name.substringAfterLast('/')}"))
                    }
                }
                return ApkBundle(format, file, order(splits), obbs, pkg, label, versionName, versionCode)
            }
        }

        private fun order(list: List<Split>): List<Split> =
            list.sortedWith(compareBy({ it.kind != Kind.BASE }, { it.owner != "base" }, { it.owner }, { it.kind.ordinal }, { it.name }))
    }
}
