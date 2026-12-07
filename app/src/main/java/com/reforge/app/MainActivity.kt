package com.reforge.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val Bg = Color(0xFF000000)
val CardC = Color(0xFF0F0F12)
val LineC = Color(0xFF26262C)
val Accent = Color(0xFF8B7CFF)
val TextC = Color(0xFFF4F4F6)
val Muted = Color(0xFF8E8E99)
val Good = Color(0xFF3DDC97)
val Warn = Color(0xFFFFB84D)
val Bad = Color(0xFFFF5C5C)

sealed class UiRow {
    data class H(val t: String) : UiRow()
    data class L(val t: String, val c: Color = TextC) : UiRow()
    data class KV(val k: String, val v: String) : UiRow()
}

class MainActivity : ComponentActivity() {
    private var analysis by mutableStateOf<Analysis?>(null)
    private var busy by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var error by mutableStateOf<String?>(null)
    private var recents by mutableStateOf(listOf<File>())

    private fun apkDir() = File(cacheDir, "apks").also { it.mkdirs() }
    private fun refreshRecents() { recents = (apkDir().listFiles() ?: emptyArray()).filter { it.name.endsWith(".apk") }.sortedByDescending { it.lastModified() } }

    private fun runAnalysis(f: File) {
        busy = true; error = null; status = "Starting"
        lifecycleScope.launch {
            try {
                val a = withContext(Dispatchers.Default) { Analyzer.analyze(applicationContext, f) { s -> status = s } }
                analysis = a
            } catch (e: Throwable) { error = "Analysis failed: ${e.javaClass.simpleName}: ${e.message}" }
            busy = false; refreshRecents()
        }
    }

    private fun importUri(uri: Uri) {
        busy = true; error = null; status = "Copying APK"
        lifecycleScope.launch {
            try {
                val f = withContext(Dispatchers.IO) {
                    var name = "app.apk"
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) }
                    }
                    name = name.replace(Regex("[^A-Za-z0-9._-]"), "_"); if (!name.endsWith(".apk")) name += ".apk"
                    val out = File(apkDir(), name)
                    contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                    out
                }
                runAnalysis(f)
            } catch (e: Throwable) { error = "Could not read file: ${e.message}"; busy = false }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        refreshRecents()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = CardC, primary = Accent, onPrimary = Color.Black, onSurface = TextC, onBackground = TextC)) {
                Box(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding()) {
                    val a = analysis
                    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) importUri(u) }
                    when {
                        busy -> Busy(status)
                        a != null -> { BackHandler { analysis = null }; Report(a) { analysis = null } }
                        else -> Home(error, recents, { picker.launch(arrayOf("*/*")) }, { runAnalysis(it) }, {
                            apkDir().listFiles()?.forEach { it.delete() }; refreshRecents()
                        })
                    }
                }
            }
        }
    }
}

@Composable
fun LogoMark(size: Int) {
    Canvas(Modifier.size(size.dp)) {
        val s = this.size.minDimension
        val sw = s * 0.045f
        drawRoundRect(Accent, Offset(s * 0.12f, s * 0.12f), Size(s * 0.76f, s * 0.76f), CornerRadius(s * 0.14f), style = Stroke(sw))
        val w = Color(0xFFF4F4F6)
        fun seg(x1: Float, y1: Float, x2: Float, y2: Float, c: Color) = drawLine(c, Offset(s * x1, s * y1), Offset(s * x2, s * y2), sw * 1.2f, StrokeCap.Round)
        seg(0.40f, 0.36f, 0.27f, 0.50f, w); seg(0.27f, 0.50f, 0.40f, 0.64f, w)
        seg(0.60f, 0.36f, 0.73f, 0.50f, w); seg(0.73f, 0.50f, 0.60f, 0.64f, w)
        seg(0.54f, 0.33f, 0.46f, 0.67f, Accent)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.height(54.dp).clip(RoundedCornerShape(27.dp)).background(if (enabled) Accent else LineC).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) Color.Black else Muted, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, color: Color = TextC, onClick: () -> Unit) {
    Box(modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, LineC, RoundedCornerShape(24.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CardC).border(1.dp, LineC, RoundedCornerShape(22.dp)).padding(16.dp), content = content)
}

@Composable
fun Home(error: String?, recents: List<File>, onPick: () -> Unit, onRecent: (File) -> Unit, onClear: () -> Unit) {
    val ctx = LocalContext.current
    var a11y by remember { mutableStateOf(RecorderService.instance != null) }
    LaunchedEffect(Unit) { while (true) { a11y = RecorderService.instance != null; delay(1000) } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Spacer(Modifier.height(36.dp))
            LogoMark(72)
            Spacer(Modifier.height(18.dp))
            Text("Reforge", color = TextC, fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Text("APK intelligence engine", color = Muted, fontSize = 15.sp)
            Spacer(Modifier.height(10.dp))
            Text("Decompile, map and record any Android app on this device, then turn everything into a complete rebuild prompt. Runs offline.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
        item { PrimaryButton("Select APK to analyze", Modifier.fillMaxWidth(), onClick = onPick) }
        if (error != null) item { CardBox { Text(error, color = Bad, fontSize = 13.sp) } }
        item {
            CardBox {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (a11y) Good else Warn))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Live recorder", color = TextC, fontWeight = FontWeight.SemiBold)
                        Text(if (a11y) "Accessibility service active" else "Enable the accessibility service to record taps and screens", color = Muted, fontSize = 12.sp)
                    }
                    if (!a11y) GhostButton("Enable", Modifier.width(92.dp)) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            }
        }
        if (recents.isNotEmpty()) {
            item { Text("Recent", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            items(recents) { f ->
                CardBox(Modifier.clickable { onRecent(f) }) {
                    Text(f.name, color = TextC, fontWeight = FontWeight.Medium)
                    Text("${f.length() / 1024 / 1024} MB", color = Muted, fontSize = 12.sp)
                }
            }
            item { GhostButton("Clear cached APKs", Modifier.fillMaxWidth(), Bad, onClear); Spacer(Modifier.height(30.dp)) }
        }
        item { Text("Use only on apps you own or are authorized to analyze.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 16.dp)) }
    }
}

@Composable
fun Busy(status: String) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        LogoMark(64)
        Spacer(Modifier.height(28.dp))
        CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
        Spacer(Modifier.height(20.dp))
        Text(status, color = TextC, fontSize = 15.sp)
        Text("Large APKs can take a minute", color = Muted, fontSize = 12.sp)
    }
}

private val TABS = listOf("Overview", "Manifest", "Code", "UI", "Strings", "Network", "Native", "Live", "Prompt")

@Composable
fun Report(a: Analysis, onClose: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            a.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))) } ?: LogoMark(44)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.label, color = TextC, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                Text(a.pkg, color = Muted, fontSize = 12.sp, maxLines = 1)
            }
            GhostButton("Close", Modifier.width(80.dp), onClick = onClose)
        }
        ScrollableTabRow(selectedTabIndex = tab, containerColor = Bg, contentColor = Accent, edgePadding = 12.dp, divider = {}) {
            TABS.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, color = if (tab == i) Accent else Muted, fontSize = 14.sp) }) }
        }
        Box(Modifier.weight(1f)) {
            when (TABS[tab]) {
                "Live" -> LiveTab(a)
                "Prompt" -> PromptTab(a)
                else -> RowsList(rowsFor(TABS[tab], a))
            }
        }
    }
}

@Composable
fun RowsList(rows: List<UiRow>) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Spacer(Modifier.height(8.dp)) }
        items(rows) { r ->
            when (r) {
                is UiRow.H -> Text(r.t, color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
                is UiRow.L -> SelectionContainer { Text(r.t, color = r.c, fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 17.sp) }
                is UiRow.KV -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(r.k, color = Muted, fontSize = 13.sp, modifier = Modifier.width(110.dp))
                    SelectionContainer { Text(r.v, color = TextC, fontSize = 13.sp) }
                }
            }
        }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

fun rowsFor(tab: String, a: Analysis): List<UiRow> {
    val r = ArrayList<UiRow>()
    fun h(t: String) = r.add(UiRow.H(t))
    fun l(t: String, c: Color = TextC) = r.add(UiRow.L(t, c))
    when (tab) {
        "Overview" -> {
            h("Identity")
            r.add(UiRow.KV("Name", a.label)); r.add(UiRow.KV("Package", a.pkg)); r.add(UiRow.KV("Version", "${a.versionName} (${a.versionCode})"))
            r.add(UiRow.KV("SDK", "min ${a.minSdk} / target ${a.targetSdk}")); r.add(UiRow.KV("Launcher", a.launcher.ifEmpty { "-" }))
            r.add(UiRow.KV("Size", "${a.size / 1024 / 1024} MB, ${a.fileCount} files")); r.add(UiRow.KV("SHA-256", a.sha256)); r.add(UiRow.KV("Signer", a.signer))
            h("Stack"); r.add(UiRow.KV("Framework", a.frameworks.joinToString("; "))); r.add(UiRow.KV("Libraries", a.libraries.joinToString(", ").ifEmpty { "-" }))
            r.add(UiRow.KV("Obfuscated", if (a.obfuscated) "Yes" else "No"))
            h("Counts"); r.add(UiRow.KV("DEX / classes", "${a.dexCount} / ${a.classCount}")); r.add(UiRow.KV("Methods", a.methodCount.toString()))
            r.add(UiRow.KV("Activities", a.components.count { it.kind == "activity" }.toString())); r.add(UiRow.KV("Services", a.components.count { it.kind == "service" }.toString()))
            r.add(UiRow.KV("Layouts", a.layouts.size.toString())); r.add(UiRow.KV("URLs", a.urls.size.toString())); r.add(UiRow.KV("Permissions", a.permissions.size.toString()))
            h("Limits of static analysis"); a.notes.forEach { l("• $it", Muted) }
        }
        "Manifest" -> {
            h("Permissions (${a.permissions.size})")
            a.permissions.forEach { p -> l(p.removePrefix("android.permission.") + (Analyzer.purpose(p)?.let { " - $it" } ?: ""), if (Analyzer.isDangerous(p)) Warn else TextC) }
            if (a.features.isNotEmpty()) { h("Features"); a.features.forEach { l(it) } }
            for (k in listOf("activity", "service", "receiver", "provider")) {
                val c = a.components.filter { it.kind == k }; if (c.isEmpty()) continue
                h("${k.replaceFirstChar { it.uppercase() }}s (${c.size})")
                c.forEach { x -> l(x.name + "  [exported=${x.exported}]", if (x.name == a.launcher) Good else TextC); x.filters.forEach { f -> l("   $f", Muted) } }
            }
            if (a.metaData.isNotEmpty()) { h("Meta-data"); a.metaData.forEach { (k, v) -> l("$k = $v") } }
            h("Application"); a.appAttrs.forEach { (k, v) -> l("$k = $v") }
        }
        "Code" -> {
            h("Packages"); a.packages.forEach { l("${it.first}  (${it.second})") }
            h("Capabilities from API references"); if (a.capabilities.isEmpty()) l("none", Muted)
            a.capabilities.forEach { l("• ${it.first}", Good); l("   ${it.second.take(6).joinToString(", ")}", Muted) }
            h("Key classes and methods"); a.classMethods.forEach { (k, v) -> l(k, Accent); l("   ${v.joinToString(", ")}", Muted) }
        }
        "UI" -> {
            if (a.layouts.isEmpty()) { h("No XML layouts"); l("Compose, Flutter, game or hybrid UI. Use Live recording to capture real screens.", Muted) }
            a.layouts.forEach { h("${it.name}  (${it.views} views)"); l(it.tree) }
        }
        "Strings" -> {
            h("String resources (${a.strings.size})"); a.strings.forEach { (k, v) -> l("$k = ${v.replace("\n", "\\n").take(140)}") }
            if (a.colors.isNotEmpty()) { h("Colors"); a.colors.forEach { (k, v) -> l("$k = $v") } }
        }
        "Network" -> {
            h("URLs (${a.urls.size})"); a.urls.forEach { l(it) }
            h("Endpoint-like paths (${a.endpoints.size})"); a.endpoints.forEach { l(it) }
            h("Credential-like strings"); if (a.secrets.isEmpty()) l("none", Muted); a.secrets.forEach { l(it, Warn) }
            h("Emails"); a.emails.forEach { l(it) }
            h("SQL in bytecode"); if (a.sql.isEmpty()) l("none", Muted); a.sql.forEach { l(it) }
        }
        "Native" -> {
            h("Native libraries (${a.nativeLibs.size})"); a.nativeLibs.forEach { l(it) }
            h("Assets (${a.assets.size})"); a.assets.forEach { l(it) }
        }
    }
    return r
}

@Composable
fun LiveTab(a: Analysis) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf<String?>(null) }
    var sessions by remember { mutableStateOf(listOf<Pair<File, Session>>()) }
    val rec = Recorder.current
    LaunchedEffect(rec) {
        while (true) {
            enabled = RecorderService.instance != null
            installed = try { ctx.packageManager.getPackageInfo(a.pkg, 0).versionName ?: "?" } catch (e: Throwable) { null }
            sessions = withContext(Dispatchers.IO) { SessionStore.list(ctx, a.pkg) }
            delay(1500)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            CardBox {
                Text("Runtime recording", color = TextC, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                Text("Records every screen, tap, text field and scroll inside ${a.label} on this phone, then adds them to the prompt. Passwords are masked.", color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(12.dp))
                StepRow("1. Accessibility service", if (enabled) "Active" else "Off", enabled)
                StepRow("2. Target installed", installed?.let { "v$it" } ?: "Not installed", installed != null)
            }
        }
        item {
            if (!enabled) PrimaryButton("Enable accessibility service", Modifier.fillMaxWidth()) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            else if (installed == null) PrimaryButton("Install ${a.label}", Modifier.fillMaxWidth()) { installApk(ctx, a) }
            else if (rec == null) PrimaryButton("Start recording and launch app", Modifier.fillMaxWidth()) {
                val li = ctx.packageManager.getLaunchIntentForPackage(a.pkg)
                if (li == null) Toast.makeText(ctx, "No launcher activity found", Toast.LENGTH_SHORT).show()
                else { Recorder.start(a.pkg); RecorderService.instance?.showOverlay(); ctx.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else PrimaryButton("Stop and save session", Modifier.fillMaxWidth()) { Recorder.stop(ctx); RecorderService.instance?.hideOverlay() }
        }
        if (installed != null && enabled) item { GhostButton("Reinstall / update from this APK", Modifier.fillMaxWidth()) { installApk(ctx, a) } }
        if (rec != null) item {
            CardBox {
                Text("● Recording", color = Bad, fontWeight = FontWeight.Bold)
                Text("${Recorder.evtCount} events, ${Recorder.snapCount} screen snapshots", color = TextC, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Recorder.last.forEach { Text(it, color = Muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
                Spacer(Modifier.height(6.dp))
                Text("Use the app normally. Tap STOP on the floating pill when finished.", color = Muted, fontSize = 12.sp)
            }
        }
        item { Text("Saved sessions (${sessions.size})", color = Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        items(sessions) { (f, s) ->
            CardBox {
                Text(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(s.startedAt)), color = TextC, fontWeight = FontWeight.Medium)
                Text("${s.events.size} events, ${s.snaps.size} screens, ${s.durationMs / 1000}s", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                GhostButton("Delete", Modifier.fillMaxWidth(), Bad) { f.delete(); sessions = sessions.filter { it.first != f } }
            }
        }
        item { Text("Tip: if install fails, the installed copy has a different signature. Uninstall it first, then install again.", color = Muted, fontSize = 11.sp); Spacer(Modifier.height(40.dp)) }
    }
}

@Composable
fun StepRow(t: String, v: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(if (ok) Good else Warn))
        Spacer(Modifier.width(10.dp))
        Text(t, color = TextC, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(v, color = if (ok) Good else Warn, fontSize = 13.sp)
    }
}

fun installApk(ctx: Context, a: Analysis) {
    try {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            Toast.makeText(ctx, "Allow installs from Reforge, then tap Install again", Toast.LENGTH_LONG).show(); return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(a.apkPath))
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Throwable) { Toast.makeText(ctx, "Install failed: ${e.message}", Toast.LENGTH_LONG).show() }
}

@Composable
fun PromptTab(a: Analysis) {
    val ctx = LocalContext.current
    var prompt by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(8.dp))
        PrimaryButton(if (prompt == null) "Generate rebuild prompt" else "Regenerate", Modifier.fillMaxWidth(), enabled = !working) {
            working = true
            scope.launch {
                prompt = withContext(Dispatchers.Default) { PromptBuilder.build(a, SessionStore.list(ctx, a.pkg).map { it.second }) }
                working = false
            }
        }
        if (working) { Spacer(Modifier.height(12.dp)); Text("Composing prompt from all evidence...", color = Muted, fontSize = 13.sp) }
        val p = prompt
        if (p != null) {
            Spacer(Modifier.height(10.dp))
            Text("${p.length / 1000} K characters, ${p.lines().size} lines", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Copy", Modifier.weight(1f)) {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("prompt", p))
                    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                }
                GhostButton("Share file", Modifier.weight(1f)) {
                    try {
                        val f = File(File(ctx.cacheDir, "prompts").also { it.mkdirs() }, "${a.pkg}_rebuild_prompt.md"); f.writeText(p)
                        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/markdown").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share prompt"))
                    } catch (e: Throwable) { Toast.makeText(ctx, "Share failed: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
            Spacer(Modifier.height(8.dp))
            val lines = remember(p) { p.lines().chunked(25).map { it.joinToString("\n") } }
            LazyColumn(Modifier.weight(1f)) {
                items(lines) { chunk -> SelectionContainer { Text(chunk, color = TextC, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp) } }
                item { Spacer(Modifier.height(40.dp)) }
            }
        }
    }
}
