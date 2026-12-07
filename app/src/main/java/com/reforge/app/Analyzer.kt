package com.reforge.app

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

data class Component(val kind: String, val name: String, val exported: String, val filters: List<String>)
data class LayoutInfo(val name: String, val path: String, val views: Int, val tree: String)

data class Analysis(
    val fileName: String, val apkPath: String, val size: Long, val sha256: String, val signer: String,
    val pkg: String, val label: String, val versionName: String, val versionCode: String,
    val minSdk: String, val targetSdk: String, val icon: Bitmap?,
    val permissions: List<String>, val features: List<String>,
    val appAttrs: Map<String, String>, val metaData: Map<String, String>,
    val components: List<Component>, val launcher: String,
    val frameworks: List<String>, val libraries: List<String>, val obfuscated: Boolean,
    val dexCount: Int, val classCount: Int, val methodCount: Int,
    val packages: List<Pair<String, Int>>, val classMethods: Map<String, List<String>>,
    val capabilities: List<Pair<String, List<String>>>,
    val urls: List<String>, val endpoints: List<String>, val secrets: List<String>,
    val emails: List<String>, val sql: List<String>,
    val layouts: List<LayoutInfo>, val strings: Map<String, String>, val colors: Map<String, String>,
    val nativeLibs: List<String>, val assets: List<String>, val fileCount: Int, val notes: List<String>
)

object Analyzer {
    private val DANGEROUS = setOf(
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "READ_CALENDAR", "WRITE_CALENDAR", "CAMERA",
        "RECORD_AUDIO", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        "READ_PHONE_STATE", "CALL_PHONE", "READ_CALL_LOG", "WRITE_CALL_LOG", "SEND_SMS", "RECEIVE_SMS",
        "READ_SMS", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "BODY_SENSORS", "ACTIVITY_RECOGNITION",
        "POST_NOTIFICATIONS", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO",
        "READ_MEDIA_AUDIO", "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE"
    )

    private val LIBS = listOf(
        "Lretrofit2/" to "Retrofit (REST client)", "Lokhttp3/" to "OkHttp", "Lcom/squareup/okhttp/" to "OkHttp (legacy)",
        "Lcom/squareup/picasso/" to "Picasso (images)", "Lcom/bumptech/glide/" to "Glide (images)", "Lcoil/" to "Coil (images)",
        "Lio/reactivex/" to "RxJava", "Lkotlinx/coroutines/" to "Kotlin Coroutines", "Landroidx/compose/" to "Jetpack Compose",
        "Landroidx/room/" to "Room (SQLite ORM)", "Ldagger/" to "Dagger/Hilt (DI)", "Lorg/koin/" to "Koin (DI)",
        "Lcom/google/firebase/" to "Firebase", "Lcom/google/android/gms/" to "Google Play Services",
        "Lcom/facebook/" to "Facebook SDK / Fresco", "Lcom/airbnb/lottie/" to "Lottie animations",
        "Lcom/google/gson/" to "Gson", "Lcom/fasterxml/jackson/" to "Jackson", "Lcom/squareup/moshi/" to "Moshi",
        "Landroidx/navigation/" to "AndroidX Navigation", "Landroidx/work/" to "WorkManager",
        "Landroidx/lifecycle/" to "AndroidX Lifecycle/ViewModel", "Landroidx/recyclerview/" to "RecyclerView",
        "Landroidx/viewpager2/" to "ViewPager2", "Lcom/google/android/material/" to "Material Components",
        "Lcom/google/android/exoplayer2/" to "ExoPlayer", "Landroidx/media3/" to "Media3", "Lio/realm/" to "Realm",
        "Lcom/google/android/play/" to "Play Core/Billing/Review", "Lcom/android/billingclient/" to "Google Play Billing",
        "Lcom/google/android/ads/" to "AdMob", "Lcom/applovin/" to "AppLovin Ads", "Lcom/unity3d/ads/" to "Unity Ads",
        "Lcom/onesignal/" to "OneSignal push", "Lcom/appsflyer/" to "AppsFlyer", "Lcom/adjust/" to "Adjust",
        "Lio/sentry/" to "Sentry", "Lcom/crashlytics/" to "Crashlytics", "Lorg/greenrobot/eventbus/" to "EventBus",
        "Lcom/jakewharton/" to "JakeWharton libs", "Lio/flutter/" to "Flutter engine", "Lcom/facebook/react/" to "React Native",
        "Lorg/apache/cordova/" to "Apache Cordova", "Lcom/getcapacitor/" to "Capacitor", "Lcom/unity3d/player/" to "Unity",
        "Lkotlin/" to "Kotlin stdlib", "Lcom/stripe/" to "Stripe", "Lcom/mapbox/" to "Mapbox", "Lorg/osmdroid/" to "osmdroid",
        "Lcom/google/mlkit/" to "ML Kit", "Lorg/tensorflow/" to "TensorFlow Lite", "Lcom/journeyapps/" to "ZXing scanner"
    )

    private val CAPS = listOf(
        "Landroid/webkit/WebView" to "WebView (embedded web content)",
        "Ljava/net/HttpURLConnection" to "HTTP via HttpURLConnection", "Ljava/net/URL" to "URL networking",
        "Ljavax/net/ssl/" to "TLS / certificate handling", "Ljava/net/Socket" to "Raw sockets",
        "Landroid/hardware/camera2/" to "Camera2 API", "Landroidx/camera/" to "CameraX", "Landroid/hardware/Camera" to "Legacy Camera",
        "Landroid/location/" to "Location services", "Lcom/google/android/gms/location/" to "Fused location",
        "Landroid/database/sqlite/" to "SQLite database", "Landroid/content/SharedPreferences" to "SharedPreferences storage",
        "Ljavax/crypto/" to "Cryptography (javax.crypto)", "Ljava/security/MessageDigest" to "Hashing",
        "Ljava/lang/reflect/" to "Reflection", "Ldalvik/system/DexClassLoader" to "Dynamic code loading (DexClassLoader)",
        "Ldalvik/system/PathClassLoader" to "Class loader usage", "Landroid/telephony/" to "Telephony",
        "Landroid/telephony/SmsManager" to "SMS sending", "Landroid/media/MediaPlayer" to "MediaPlayer audio/video",
        "Landroid/media/MediaRecorder" to "Audio/Video recording", "Landroid/media/AudioRecord" to "Raw audio capture",
        "Landroid/hardware/biometrics/" to "Biometrics", "Landroidx/biometric/" to "AndroidX Biometric",
        "Landroid/bluetooth/" to "Bluetooth", "Landroid/nfc/" to "NFC", "Landroid/hardware/SensorManager" to "Sensors",
        "Landroid/app/AlarmManager" to "Alarms / scheduling", "Landroid/app/NotificationManager" to "Notifications",
        "Landroid/content/ClipboardManager" to "Clipboard", "Landroid/accounts/" to "Account manager",
        "Landroid/provider/ContactsContract" to "Contacts", "Landroid/provider/Telephony" to "SMS provider",
        "Landroid/speech/" to "Speech recognition / TTS", "Landroid/net/VpnService" to "VPN service",
        "Landroid/accessibilityservice/" to "Accessibility service", "Landroid/app/admin/" to "Device admin",
        "Landroid/media/projection/" to "Screen capture", "Landroid/view/WindowManager" to "Overlay / window manager",
        "Landroid/net/wifi/" to "Wi-Fi", "Landroid/os/Vibrator" to "Vibration", "Landroid/print/" to "Printing",
        "Landroid/app/DownloadManager" to "Download manager", "Landroid/content/pm/PackageInstaller" to "Package installer",
        "Landroid/graphics/Canvas" to "Custom 2D drawing", "Landroid/opengl/" to "OpenGL"
    )

    private val PERM_PURPOSE = mapOf(
        "INTERNET" to "network access", "ACCESS_NETWORK_STATE" to "connectivity checks", "CAMERA" to "camera capture",
        "RECORD_AUDIO" to "microphone", "ACCESS_FINE_LOCATION" to "precise location", "ACCESS_COARSE_LOCATION" to "approximate location",
        "READ_CONTACTS" to "read contacts", "POST_NOTIFICATIONS" to "show notifications", "VIBRATE" to "haptics",
        "WAKE_LOCK" to "keep device awake", "FOREGROUND_SERVICE" to "long-running foreground work",
        "RECEIVE_BOOT_COMPLETED" to "start after reboot", "READ_EXTERNAL_STORAGE" to "read shared storage",
        "WRITE_EXTERNAL_STORAGE" to "write shared storage", "BLUETOOTH_CONNECT" to "Bluetooth devices",
        "USE_BIOMETRIC" to "biometric login", "SYSTEM_ALERT_WINDOW" to "draw over other apps", "BILLING" to "in-app purchases",
        "READ_PHONE_STATE" to "phone/device state", "SCHEDULE_EXACT_ALARM" to "exact alarms"
    )
    fun purpose(p: String) = PERM_PURPOSE[p.substringAfterLast('.')]

    private val urlRe = Regex("https?://[^\\s\"'<>\\\\]{4,200}")
    private val emailRe = Regex("[A-Za-z0-9._%+-]{2,}@[A-Za-z0-9.-]{2,}\\.[A-Za-z]{2,6}")
    private val endpointRe = Regex("^/[A-Za-z0-9_\\-./{}]{3,100}$")
    private val noiseHosts = listOf("schemas.android.com", "w3.org", "xmlpull.org", "apache.org", "ns.adobe.com",
        "java.sun.com", "xml.org", "example.com", "purl.org", "sun.com", "creativecommons.org")
    private val secretRes = listOf(
        "Google API key" to Regex("AIza[0-9A-Za-z_\\-]{35}"),
        "AWS access key" to Regex("AKIA[0-9A-Z]{16}"),
        "GitHub token" to Regex("gh[pousr]_[A-Za-z0-9]{36}"),
        "Slack token" to Regex("xox[abprs]-[A-Za-z0-9-]{10,}"),
        "Stripe key" to Regex("[sp]k_(live|test)_[0-9a-zA-Z]{16,}"),
        "Private key block" to Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
        "JWT" to Regex("eyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}"),
        "Firebase DB" to Regex("https://[a-z0-9-]+\\.firebaseio\\.com")
    )
    private val noiseRes = listOf("abc_", "m3_", "mtrl_", "common_google", "firebase_", "gcm_", "google_", "status_bar_",
        "material_", "exo_", "androidx", "fallback_menu", "call_notification", "ic_", "appbar_", "bottom_sheet", "character_counter",
        "clear_text", "copy", "error_icon", "expand_button", "fab_", "icon_content", "item_view_role", "jumpToEnd", "mtrl", "password_toggle",
        "path_password", "search_menu", "searchview", "side_sheet", "state_", "summary_collapsed", "tooltip", "preference_", "gms_", "cast_", "mr_")

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun toBitmap(d: Drawable): Bitmap {
        val bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); d.setBounds(0, 0, 192, 192); d.draw(c); return bmp
    }

    private fun dot(d: String) = d.removePrefix("L").removeSuffix(";").replace('/', '.')

    fun analyze(ctx: Context, apk: File, log: (String) -> Unit): Analysis {
        val notes = ArrayList<String>()
        log("Opening archive")
        val zip = ZipFile(apk)
        val entries = zip.entries().toList().filter { !it.isDirectory }
        val names = entries.map { it.name }
        val sizes = entries.associate { it.name to it.size }
        fun bytes(n: String): ByteArray? = try {
            zip.getEntry(n)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
        } catch (e: Throwable) { null }

        log("Computing SHA-256")
        val sha = sha256(apk)

        log("Reading package identity and signature")
        val pm = ctx.packageManager
        val pi = try { pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) } catch (e: Throwable) { null }
        var label = ""; var icon: Bitmap? = null; var signer = "unknown"
        if (pi != null) {
            pi.applicationInfo?.let { ai ->
                ai.sourceDir = apk.path; ai.publicSourceDir = apk.path
                label = try { ai.loadLabel(pm).toString() } catch (e: Throwable) { "" }
                icon = try { toBitmap(ai.loadIcon(pm)) } catch (e: Throwable) { null }
            }
            signer = try {
                val sig = pi.signingInfo?.apkContentsSigners?.firstOrNull()
                if (sig != null) MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } else "unsigned/unknown"
            } catch (e: Throwable) { "unknown" }
        } else notes.add("PackageManager could not parse this APK (split/bundle or corrupted). Static parsing continues.")

        log("Decoding resources.arsc")
        val table = bytes("resources.arsc")?.let { Arsc.parse(it) }
        if (table == null) notes.add("resources.arsc missing or unreadable: resource names are not resolved.")
        val res: (Int) -> String? = { id -> table?.names?.get(id) }

        log("Decoding AndroidManifest.xml")
        val mf = bytes("AndroidManifest.xml")?.let { Axml.parse(it, res) }
        if (mf == null) notes.add("AndroidManifest.xml could not be decoded.")
        val pkgName = mf?.attrs?.get("package") ?: pi?.packageName ?: "unknown"
        fun fq(n: String) = if (n.startsWith(".")) pkgName + n else if (!n.contains('.')) "$pkgName.$n" else n

        val perms = ArrayList<String>(); val feats = ArrayList<String>()
        var minSdk = "?"; var targetSdk = "?"
        val appAttrs = LinkedHashMap<String, String>(); val meta = LinkedHashMap<String, String>()
        val comps = ArrayList<Component>(); var launcher = ""
        mf?.children?.forEach { c ->
            when (c.tag) {
                "uses-sdk" -> { minSdk = c.attrs["minSdkVersion"] ?: minSdk; targetSdk = c.attrs["targetSdkVersion"] ?: targetSdk }
                "uses-permission", "uses-permission-sdk-23" -> c.attrs["name"]?.let { perms.add(it) }
                "uses-feature" -> feats.add((c.attrs["name"] ?: "glEsVersion=" + (c.attrs["glEsVersion"] ?: "")) + (if (c.attrs["required"] == "false") " (optional)" else ""))
                "application" -> {
                    appAttrs.putAll(c.attrs)
                    for (k in c.children) when (k.tag) {
                        "meta-data" -> meta[k.attrs["name"] ?: "?"] = k.attrs["value"] ?: k.attrs["resource"] ?: ""
                        "activity", "activity-alias", "service", "receiver", "provider" -> {
                            val nm = fq(k.attrs["name"] ?: k.attrs["targetActivity"] ?: "?")
                            val filters = ArrayList<String>()
                            var isLauncher = false
                            for (f in k.children.filter { it.tag == "intent-filter" }) {
                                val acts = f.children.filter { it.tag == "action" }.mapNotNull { it.attrs["name"] }
                                val cats = f.children.filter { it.tag == "category" }.mapNotNull { it.attrs["name"] }
                                val data = f.children.filter { it.tag == "data" }.map { d -> d.attrs.entries.joinToString(" ") { "${it.key}=${it.value}" } }
                                if (acts.contains("android.intent.action.MAIN") && cats.any { it.contains("LAUNCHER") }) isLauncher = true
                                filters.add("actions=$acts categories=${cats.map { it.substringAfterLast('.') }}" + (if (data.isNotEmpty()) " data=$data" else ""))
                            }
                            if (isLauncher && launcher.isEmpty()) launcher = nm
                            val exp = k.attrs["exported"] ?: if (filters.isNotEmpty()) "true (implicit)" else "false"
                            comps.add(Component(k.tag.replace("activity-alias", "activity"), nm, exp, filters))
                        }
                    }
                }
            }
        }
        val versionName = mf?.attrs?.get("versionName") ?: pi?.versionName ?: "?"
        val versionCode = mf?.attrs?.get("versionCode") ?: "?"
        if (label.isEmpty()) label = appAttrs["label"]?.let { v -> if (v.startsWith("@string/")) table?.byType("string/")?.firstOrNull { it.first == v.removePrefix("@string/") }?.second else v } ?: pkgName

        log("Scanning DEX bytecode")
        val dexNames = names.filter { Regex("classes\\d*\\.dex").matches(it) }.sorted()
        val allClasses = ArrayList<String>(); val supers = HashMap<String, String>()
        val owners = HashMap<String, HashSet<String>>()
        val urls = LinkedHashSet<String>(); val endpoints = LinkedHashSet<String>(); val secrets = LinkedHashSet<String>()
        val emails = LinkedHashSet<String>(); val sql = LinkedHashSet<String>()
        var methodCount = 0
        for (dn in dexNames) {
            log("Parsing $dn")
            val d = (try { bytes(dn)?.let { Dex.parse(it) } } catch (e: Throwable) { notes.add("$dn failed: ${e.message}"); null }) ?: continue
            allClasses.addAll(d.classes); supers.putAll(d.supers); methodCount += d.methodCount
            for ((k, v) in d.methods) owners.getOrPut(k) { HashSet() }.addAll(v)
            for (s in d.strings) {
                if (s.length < 4 || s.length > 2000) continue
                if (s.contains("http")) for (m in urlRe.findAll(s)) {
                    val u = m.value.trimEnd('.', ',', ')', ';')
                    if (noiseHosts.none { u.contains(it) } && urls.size < 500) urls.add(u)
                }
                for ((lbl, re) in secretRes) if (secrets.size < 60) re.find(s)?.let { secrets.add("$lbl: ${it.value.take(8)}… (${it.value.length} chars)") }
                if (s.length < 100 && s.contains('@') && emails.size < 40) emailRe.find(s)?.let { emails.add(it.value) }
                if (s.length in 4..100 && endpoints.size < 300 && endpointRe.matches(s) && s.count { it == '/' } >= 1 &&
                    s.any { it.isLetter() } && listOf("/proc/", "/system/", "/data/", "/sys/", "/dev/", "/res/", "/etc/", "/storage/", "/mnt/").none { s.startsWith(it) }) endpoints.add(s)
                if (s.length >= 15 && sql.size < 120) {
                    val l = s.take(12).lowercase()
                    if (l.startsWith("create table") || l.startsWith("select ") || l.startsWith("insert into") || l.startsWith("alter table") || l.startsWith("delete from") || l.startsWith("create index")) sql.add(s.take(300))
                }
            }
        }
        if (dexNames.isEmpty()) notes.add("No classes.dex found: this app is likely not Java/Kotlin-based, or the APK is a split without code.")

        var appPrefix = "L" + pkgName.replace('.', '/') + "/"
        var appClasses = allClasses.filter { it.startsWith(appPrefix) }
        if (appClasses.isEmpty() && launcher.isNotEmpty()) {
            val seg = launcher.split('.').dropLast(1).take(2).joinToString("/")
            appPrefix = "L$seg/"; appClasses = allClasses.filter { it.startsWith(appPrefix) }
            notes.add("Manifest package differs from code package; code root inferred as ${appPrefix.removePrefix("L")}.")
        }
        val classSet = HashSet(allClasses)
        val libs = LIBS.filter { (pre, _) -> allClasses.any { it.startsWith(pre) } }.map { it.second }.distinct()
        val shortNames = allClasses.map { it.removeSuffix(";").substringAfterLast('/') }
        val obf = allClasses.size > 50 && shortNames.count { it.length <= 2 }.toDouble() / allClasses.size > 0.25
        if (obf) notes.add("Code appears obfuscated (R8/ProGuard): class/method names are mostly meaningless; behavior is inferred from APIs, strings and runtime recording.")

        val pk = HashMap<String, Int>()
        for (c in appClasses) {
            val rel = c.removePrefix(appPrefix).removeSuffix(";")
            val dir = rel.substringBeforeLast('/', "")
            val key = if (dir.isEmpty()) "(root)" else dir.split('/').take(2).joinToString("/")
            pk[key] = (pk[key] ?: 0) + 1
        }
        val packages = pk.entries.sortedByDescending { it.value }.take(40).map { it.key to it.value }

        fun cleanMethods(c: String) = (owners[c] ?: emptySet()).filter { !it.startsWith("<") && !it.startsWith("access$") && !it.startsWith("lambda$") && !it.startsWith("\$r8") && !it.startsWith("\$values") && it.length > 1 }.sorted().take(30)
        val classMethods = LinkedHashMap<String, List<String>>()
        for (c in comps.filter { it.kind != "provider" }) {
            val desc = "L" + c.name.replace('.', '/') + ";"
            val m = cleanMethods(desc); if (m.isNotEmpty()) classMethods[c.name] = m
        }
        appClasses.filter { it.removeSuffix(";").substringAfterLast('/').length > 2 && !it.contains("/R$") && !it.endsWith("BuildConfig;") }
            .sortedByDescending { owners[it]?.size ?: 0 }.take(45).forEach { c ->
                val m = cleanMethods(c); if (m.isNotEmpty() && !classMethods.containsKey(dot(c))) classMethods[dot(c)] = m
            }

        val caps = ArrayList<Pair<String, List<String>>>()
        for ((pre, lbl) in CAPS) {
            val hits = owners.entries.filter { !classSet.contains(it.key) && it.key.startsWith(pre) }
            if (hits.isNotEmpty()) caps.add(lbl to hits.flatMap { h -> h.value.filter { !it.startsWith("<") }.map { dot(h.key).substringAfterLast('.') + "." + it } }.distinct().sorted().take(10))
        }

        log("Decoding layouts and resources")
        val strMap = LinkedHashMap<String, String>()
        table?.byType("string/")?.forEach { (k, v) -> if (strMap.size < 600 && noiseRes.none { k.startsWith(it) } && v.isNotBlank()) strMap[k] = v }
        val colors = LinkedHashMap<String, String>()
        table?.byType("color/")?.forEach { (k, v) -> if (colors.size < 60 && v.startsWith("#") && noiseRes.none { k.startsWith(it) }) colors[k] = v }

        fun rv(v: String): String = if (v.startsWith("@string/")) "$v (\"${strMap[v.removePrefix("@string/")] ?: "?"}\")" else v
        fun render(n: AxNode, d: Int, sb: StringBuilder, cnt: IntArray) {
            if (cnt[0] >= 150) return
            cnt[0]++
            val keys = listOf("id", "text", "hint", "contentDescription", "src", "srcCompat", "onClick", "orientation", "name", "layout", "class", "title", "background")
            val at = keys.mapNotNull { k -> n.attrs[k]?.let { "$k=${rv(it)}" } }
            sb.append("  ".repeat(d)).append(n.tag.substringAfterLast('.'))
            if (at.isNotEmpty()) sb.append(" [").append(at.joinToString(", ")).append("]")
            sb.append('\n')
            n.children.forEach { render(it, d + 1, sb, cnt) }
        }
        val layoutPaths = LinkedHashMap<String, String>()
        table?.byType("layout/")?.forEach { (k, v) -> if (v.endsWith(".xml") && !layoutPaths.containsKey(k)) layoutPaths[k] = v }
        if (layoutPaths.isEmpty()) names.filter { Regex("res/layout[^/]*/[^/]+\\.xml").matches(it) }.forEach { layoutPaths[it.substringAfterLast('/').removeSuffix(".xml")] = it }
        val appLayoutFirst = layoutPaths.entries.sortedBy { e -> noiseRes.any { e.key.startsWith(it) } || e.key.startsWith("abc_") || e.key.startsWith("design_") || e.key.startsWith("notification_") || e.key.startsWith("mtrl") }
        val layouts = ArrayList<LayoutInfo>()
        for ((nm, path) in appLayoutFirst) {
            if (layouts.size >= 200) break
            val root = bytes(path)?.let { Axml.parse(it, res) } ?: continue
            val sb = StringBuilder(); val cnt = intArrayOf(0); render(root, 0, sb, cnt)
            layouts.add(LayoutInfo(nm, path, cnt[0], sb.toString().trimEnd()))
        }

        val frameworks = ArrayList<String>()
        if (names.any { it.endsWith("libflutter.so") }) frameworks.add("Flutter (Dart UI; widgets are not in XML layouts)")
        if (names.any { it.endsWith("libreactnativejni.so") || it.contains("index.android.bundle") }) frameworks.add("React Native (JS bundle in assets)")
        if (names.any { it.endsWith("libil2cpp.so") || it.endsWith("libunity.so") }) frameworks.add("Unity (IL2CPP/game engine)")
        if (names.any { it.endsWith("libmonodroid.so") || it.endsWith(".dll") }) frameworks.add("Xamarin / .NET MAUI")
        if (names.any { it.startsWith("assets/www/") || it.startsWith("assets/public/") }) frameworks.add("Hybrid web app (Cordova/Capacitor assets/www)")
        if (libs.contains("Jetpack Compose")) frameworks.add("Native Android with Jetpack Compose")
        if (libs.contains("Kotlin stdlib")) frameworks.add("Kotlin") else if (dexNames.isNotEmpty()) frameworks.add("Java")
        if (frameworks.none { it.startsWith("Native") || it.startsWith("Flutter") || it.startsWith("React") || it.startsWith("Unity") || it.startsWith("Xamarin") || it.startsWith("Hybrid") } && layouts.isNotEmpty()) frameworks.add("Native Android Views (XML layouts)")

        val nativeLibs = names.filter { it.startsWith("lib/") && it.endsWith(".so") }.map { "${it.removePrefix("lib/")} (${(sizes[it] ?: 0) / 1024} KB)" }.take(80)
        val assets = names.filter { it.startsWith("assets/") }.map { it.removePrefix("assets/") }.take(200)
        notes.add("Static analysis only: reflection, dynamic code loading, native code and server-side logic are not visible here. Layout→screen pairing is heuristic.")
        zip.close()

        return Analysis(
            apk.name, apk.path, apk.length(), sha, signer, pkgName, label, versionName, versionCode, minSdk, targetSdk, icon,
            perms.distinct(), feats, appAttrs, meta, comps, launcher, frameworks, libs, obf,
            dexNames.size, allClasses.size, methodCount, packages, classMethods, caps,
            urls.toList(), endpoints.toList(), secrets.toList(), emails.toList(), sql.toList(),
            layouts, strMap, colors, nativeLibs, assets, names.size, notes
        )
    }

    fun isDangerous(p: String) = DANGEROUS.contains(p.substringAfterLast('.'))
}
