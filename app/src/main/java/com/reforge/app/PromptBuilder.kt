package com.reforge.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PromptBuilder {
    private fun snake(s: String) = s.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

    private fun layoutFor(a: Analysis, activity: String): LayoutInfo? {
        val simple = activity.substringAfterLast('.')
        val base = snake(simple).removeSuffix("_activity").removePrefix("activity_")
        val candidates = listOf(snake(simple).removeSuffix("_activity").let { "activity_$it" }, "activity_$base", base, "${base}_activity", "fragment_$base", "layout_$base")
        return candidates.firstNotNullOfOrNull { c -> a.layouts.firstOrNull { it.name == c } }
    }

    fun build(a: Analysis, sessions: List<Session>): String {
        val sb = StringBuilder()
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        fun h1(t: String) { sb.append("\n\n## ").append(t).append("\n\n") }
        fun ln(t: String = "") { sb.append(t).append('\n') }

        ln("# MASTER BUILD PROMPT: recreate \"${a.label}\" (${a.pkg})")
        ln()
        ln("> Generated offline by Reforge from (1) static analysis of the APK and (2) ${sessions.size} live recorded session(s) on a real device. No AI API or network service was used to produce this document. Every fact below was observed in the artifact; anything inferred is marked INFERRED, anything not observable is listed under UNKNOWNS.")

        h1("0. Your task")
        ln("You are a senior Android engineer. Rebuild the application described below as a complete, compiling, runnable Android project that reproduces its screens, navigation, behavior, data model and visual structure as faithfully as the evidence allows.")
        ln()
        ln("Hard requirements:")
        ln("1. Deliver the FULL project: settings.gradle(.kts), root and app build files, AndroidManifest.xml, every Kotlin/Java source file, every resource file (layouts/Compose, strings, colors, themes, drawables as vectors), and a README with build steps. No placeholders, no TODO, no \"left as an exercise\", no omitted files.")
        ln("2. The app must work fully offline. Do NOT call any AI/LLM API. Where the original talked to a backend (section 8), create a repository interface plus a local fake implementation seeded with realistic sample data consistent with the observed screens, so every screen is functional without internet. Keep the endpoint list as documented constants so a real implementation can be swapped in.")
        ln("3. Match the observed UI text, ids, screen order and interaction flow exactly where given. Use the same package name and minimum/target SDK.")
        ln("4. Build order: manifest and permissions -> data layer -> navigation graph -> each screen with its view-model/state -> theming -> polish. After writing, self-review against the acceptance checklist in section 12 and fix every gap.")

        h1("1. Identity")
        ln("- App name: ${a.label}")
        ln("- Package / applicationId: ${a.pkg}")
        ln("- Version: ${a.versionName} (code ${a.versionCode})")
        ln("- minSdk ${a.minSdk}, targetSdk ${a.targetSdk}")
        ln("- Launcher activity: ${a.launcher.ifEmpty { "not found" }}")
        ln("- APK size: ${a.size / 1024 / 1024} MB, ${a.fileCount} files, ${a.dexCount} dex, ${a.classCount} classes, ${a.methodCount} method refs")
        ln("- Signer SHA-256: ${a.signer}")
        if (a.appAttrs.isNotEmpty()) ln("- Application flags: " + a.appAttrs.filterKeys { it in listOf("debuggable", "allowBackup", "usesCleartextTraffic", "networkSecurityConfig", "theme", "supportsRtl", "largeHeap", "hardwareAccelerated") }.entries.joinToString(", ") { "${it.key}=${it.value}" })

        h1("2. Technology stack")
        ln("Detected frameworks: ${a.frameworks.joinToString("; ").ifEmpty { "unknown" }}")
        ln("Detected libraries (from class prefixes): ${a.libraries.joinToString(", ").ifEmpty { "none identified" }}")
        ln()
        ln("Use equivalent modern libraries for the same roles (networking, images, DI, persistence, navigation). Code obfuscated: ${if (a.obfuscated) "YES, names below may be meaningless" else "no"}.")

        h1("3. Manifest: permissions")
        if (a.permissions.isEmpty()) ln("(none)") else a.permissions.forEach { p ->
            ln("- $p" + (Analyzer.purpose(p)?.let { " : $it" } ?: "") + (if (Analyzer.isDangerous(p)) "  [runtime permission: request it at the right moment with rationale]" else ""))
        }
        if (a.features.isNotEmpty()) { ln(); ln("Features: " + a.features.joinToString(", ")) }
        if (a.metaData.isNotEmpty()) { ln(); ln("Meta-data:"); a.metaData.entries.take(40).forEach { ln("- ${it.key} = ${it.value}") } }

        h1("4. Manifest: components")
        for (k in listOf("activity", "service", "receiver", "provider")) {
            val l = a.components.filter { it.kind == k }
            if (l.isEmpty()) continue
            ln("### ${k}s (${l.size})")
            l.forEach { c ->
                ln("- ${c.name}  (exported=${c.exported})")
                c.filters.forEach { ln("    intent-filter: $it") }
            }
        }

        h1("5. Architecture (INFERRED)")
        ln("App code root packages (class count):")
        a.packages.take(25).forEach { ln("- ${it.first}: ${it.second}") }
        ln()
        ln("Key classes and the method names found in their bytecode (these hint at responsibilities):")
        a.classMethods.entries.take(45).forEach { ln("- ${it.key}: ${it.value.joinToString(", ")}") }
        ln()
        ln("Capabilities proven by framework API references:")
        if (a.capabilities.isEmpty()) ln("- none detected") else a.capabilities.forEach { ln("- ${it.first}  (e.g. ${it.second.take(5).joinToString(", ")})") }

        h1("6. Screens and static UI structure")
        val shown = HashSet<String>()
        a.components.filter { it.kind == "activity" }.forEach { c ->
            ln("### Screen: ${c.name}" + (if (c.name == a.launcher) "  (LAUNCHER)" else ""))
            val lay = layoutFor(a, c.name)
            if (lay != null) { shown.add(lay.name); ln("Layout ${lay.name} (${lay.views} views, pairing is heuristic):"); ln("```"); ln(lay.tree); ln("```") }
            else ln("No XML layout paired (Compose/Flutter/obfuscated or set programmatically); use the runtime snapshots in section 7.")
        }
        val rest = a.layouts.filter { it.name !in shown }.take(40)
        if (rest.isNotEmpty()) {
            ln(); ln("### Other layouts (fragments, list items, dialogs, includes)")
            rest.forEach { ln("#### ${it.name}"); ln("```"); ln(it.tree); ln("```") }
        }

        h1("7. Observed runtime behavior (recorded on a real device)")
        if (sessions.isEmpty()) {
            ln("No live session recorded. Record at least one with the Live tab for navigation flow, real UI text and user-input behavior; until then behavior is INFERRED from static evidence only.")
        } else sessions.forEachIndexed { i, s ->
            ln("### Session ${i + 1}: ${df.format(Date(s.startedAt))}, ${s.durationMs / 1000}s, ${s.events.size} events, ${s.snaps.size} screen snapshots")
            val screens = s.events.filter { it.type == "SCREEN" }.map { it.screen }.fold(ArrayList<String>()) { acc, x -> if (acc.lastOrNull() != x) acc.add(x); acc }
            ln("Screen sequence: " + screens.joinToString(" -> ") { it.substringAfterLast('.') })
            ln()
            ln("Transitions (user action -> resulting screen):")
            var lastAct: Evt? = null
            s.events.forEach { e ->
                if (e.type == "CLICK" || e.type == "LONG_CLICK") lastAct = e
                if (e.type == "SCREEN") {
                    val la = lastAct
                    if (la != null && e.t - la.t < 3500) ln("- ${la.screen.substringAfterLast('.')} --[${la.type} ${la.id ?: ""} \"${la.text ?: la.desc ?: ""}\"]--> ${e.screen.substringAfterLast('.')}")
                    lastAct = null
                }
            }
            ln()
            ln("Chronological interaction log:")
            s.events.take(500).forEach { e ->
                ln("- [+%.1fs] %s in %s: id=%s text=\"%s\"%s".format(e.t / 1000.0, e.type, e.screen.substringAfterLast('.'), e.id ?: "-", e.text ?: "", if (e.desc != null) " desc=\"${e.desc}\"" else ""))
            }
            ln()
            ln("Most complete UI snapshot per screen (view hierarchy: class #id \"text\" [flags] [bounds in px]):")
            s.snaps.groupBy { it.screen }.forEach { (scr, list) ->
                val best = list.maxByOrNull { it.lines.size } ?: return@forEach
                ln("#### ${scr.substringAfterLast('.')} (${list.size} snapshot(s))")
                ln("```"); best.lines.take(220).forEach { ln(it) }; ln("```")
            }
        }

        h1("8. Data and networking")
        ln("Endpoints / base URLs found in code (the original backend is NOT reachable by you; mock it):")
        if (a.urls.isEmpty()) ln("- none") else a.urls.take(80).forEach { ln("- $it") }
        if (a.endpoints.isNotEmpty()) { ln(); ln("Endpoint-like paths (typical Retrofit annotations):"); a.endpoints.take(80).forEach { ln("- $it") } }
        if (a.sql.isNotEmpty()) { ln(); ln("SQL found in bytecode (reveals the local schema; recreate these tables):"); a.sql.take(40).forEach { ln("- $it") } }
        if (a.secrets.isNotEmpty()) { ln(); ln("Credential-like strings detected (do NOT reuse; generate your own placeholders in config):"); a.secrets.forEach { ln("- $it") } }
        if (a.emails.isNotEmpty()) { ln(); ln("Emails: " + a.emails.joinToString(", ")) }

        h1("9. Resources")
        ln("String resources (name = value). Recreate res/values/strings.xml with these exact keys and values:")
        a.strings.entries.take(300).forEach { ln("- ${it.key} = ${it.value.replace("\n", "\\n").take(160)}") }
        if (a.colors.isNotEmpty()) { ln(); ln("Colors:"); a.colors.forEach { ln("- ${it.key} = ${it.value}") } }

        h1("10. Native code and assets")
        ln("Native libraries: ${if (a.nativeLibs.isEmpty()) "none" else a.nativeLibs.take(30).joinToString(", ")}")
        ln("Assets: ${if (a.assets.isEmpty()) "none" else a.assets.take(60).joinToString(", ")}")
        ln("Where native code or assets carry core logic, re-implement the behavior in Kotlin using what the runtime recording shows.")

        h1("11. UNKNOWNS (do not invent silently; choose sensible defaults and document them)")
        a.notes.forEach { ln("- $it") }
        ln("- Server responses, authentication tokens and business rules that live on the backend.")
        ln("- Pixel-exact fonts, images and animation timings unless visible in resources.")

        h1("12. Acceptance checklist")
        ln("- [ ] Project builds with a clean Gradle sync, no missing files.")
        ln("- [ ] Package ${a.pkg}, minSdk ${a.minSdk}, targetSdk ${a.targetSdk}.")
        ln("- [ ] Launcher opens ${a.launcher.substringAfterLast('.').ifEmpty { "the main screen" }}.")
        a.components.filter { it.kind == "activity" }.take(30).forEach { ln("- [ ] Screen ${it.name.substringAfterLast('.')} exists, with the layout/text above.") }
        ln("- [ ] Every transition listed in section 7 works.")
        ln("- [ ] Every permission in section 3 is declared and requested where needed.")
        ln("- [ ] All data flows work offline through fake repositories.")
        ln("- [ ] No call to any AI/LLM API anywhere.")
        ln()
        ln("Now produce the entire project, file by file, each file in its own fenced code block preceded by its path.")
        return sb.toString()
    }
}
