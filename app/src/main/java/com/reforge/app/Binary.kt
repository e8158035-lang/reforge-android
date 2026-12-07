package com.reforge.app

class Rd(val a: ByteArray) {
    fun u8(p: Int) = a[p].toInt() and 0xff
    fun u16(p: Int) = u8(p) or (u8(p + 1) shl 8)
    fun i32(p: Int) = u8(p) or (u8(p + 1) shl 8) or (u8(p + 2) shl 16) or (u8(p + 3) shl 24)
}

class AxNode(val tag: String) {
    val attrs = LinkedHashMap<String, String>()
    val children = ArrayList<AxNode>()
    fun walk(f: (AxNode) -> Unit) { f(this); for (c in children) c.walk(f) }
}

/** Android binary XML (manifest, layouts, res/xml) decoder. */
object Axml {
    private val known = mapOf(
        0x01010003 to "name", 0x01010001 to "label", 0x01010002 to "icon", 0x01010000 to "theme",
        0x0101021b to "versionCode", 0x0101021c to "versionName", 0x0101020c to "minSdkVersion",
        0x01010270 to "targetSdkVersion", 0x01010010 to "exported", 0x0101000f to "debuggable",
        0x01010280 to "allowBackup", 0x01010024 to "value", 0x01010025 to "resource",
        0x010100d0 to "id", 0x0101014f to "text", 0x01010150 to "hint", 0x0101026f to "onClick",
        0x010100c4 to "orientation", 0x01010119 to "src"
    )

    fun readPool(r: Rd, start: Int): Array<String> {
        val hs = r.u16(start + 2)
        val count = r.i32(start + 8)
        val flags = r.i32(start + 16)
        val strStart = r.i32(start + 20)
        val utf8 = (flags and 0x100) != 0
        val out = Array(count) { "" }
        for (i in 0 until count) {
            try {
                val off = r.i32(start + hs + 4 * i)
                var p = start + strStart + off
                if (utf8) {
                    if ((r.u8(p) and 0x80) != 0) p += 2 else p += 1
                    var bl = r.u8(p); p++
                    if ((bl and 0x80) != 0) { bl = ((bl and 0x7f) shl 8) or r.u8(p); p++ }
                    out[i] = String(r.a, p, bl, Charsets.UTF_8)
                } else {
                    var l = r.u16(p); p += 2
                    if ((l and 0x8000) != 0) { l = ((l and 0x7fff) shl 16) or r.u16(p); p += 2 }
                    out[i] = String(r.a, p, l * 2, Charsets.UTF_16LE)
                }
            } catch (e: Throwable) { }
        }
        return out
    }

    fun dim(data: Int): String {
        val mult = floatArrayOf(0.00390625f, 3.051758E-5f, 1.192093E-7f, 4.656613E-10f)
        val v = (data and 0xffffff00.toInt()).toFloat() * mult[(data shr 4) and 3]
        val unit = arrayOf("px", "dip", "sp", "pt", "in", "mm").getOrElse(data and 0xf) { "" }
        val s = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(v)
        return s + unit
    }

    fun value(t: Int, data: Int, raw: Int, pool: Array<String>, res: (Int) -> String?): String = when (t) {
        0x03 -> pool.getOrElse(if (raw >= 0) raw else data) { "" }
        0x01 -> res(data)?.let { "@$it" } ?: "@0x%08x".format(data)
        0x02 -> "?0x%08x".format(data)
        0x04 -> java.lang.Float.intBitsToFloat(data).toString()
        0x05 -> dim(data)
        0x10 -> data.toString()
        0x11 -> "0x%x".format(data)
        0x12 -> if (data != 0) "true" else "false"
        in 0x1c..0x1f -> "#%08x".format(data)
        else -> data.toString()
    }

    fun parse(a: ByteArray, resName: (Int) -> String? = { null }): AxNode? {
        try {
            if (a.size < 16) return null
            val r = Rd(a)
            if (r.u16(0) != 0x0003) return null
            var p = r.u16(2)
            val end = minOf(r.i32(4), a.size)
            var pool = arrayOf<String>()
            var ids = IntArray(0)
            val stack = ArrayList<AxNode>()
            var root: AxNode? = null
            while (p + 8 <= end) {
                val t = r.u16(p); val hs = r.u16(p + 2); val sz = r.i32(p + 4)
                if (sz <= 0) break
                when (t) {
                    0x0001 -> pool = readPool(r, p)
                    0x0180 -> { val n = (sz - hs) / 4; ids = IntArray(n) { r.i32(p + hs + 4 * it) } }
                    0x0102 -> {
                        val node = AxNode(pool.getOrElse(r.i32(p + 20)) { "?" })
                        val cnt = r.u16(p + 28)
                        val aStart = p + 16 + r.u16(p + 24)
                        val aSize = maxOf(r.u16(p + 26), 20)
                        for (k in 0 until cnt) {
                            val q = aStart + k * aSize
                            val an = r.i32(q + 4)
                            var name = pool.getOrElse(an) { "" }
                            if (name.isEmpty()) name = known[ids.getOrElse(an) { 0 }] ?: "attr_$an"
                            val raw = r.i32(q + 8); val vt = r.u8(q + 15); val data = r.i32(q + 16)
                            node.attrs[name] = value(vt, data, raw, pool, resName)
                        }
                        if (stack.isEmpty()) { if (root == null) root = node } else stack.last().children.add(node)
                        stack.add(node)
                    }
                    0x0103 -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                }
                p += sz
            }
            return root
        } catch (e: Throwable) { return null }
    }
}

class ResTable(val names: HashMap<Int, String>, val values: HashMap<Int, String>) {
    fun byType(prefix: String): List<Pair<String, String>> =
        names.entries.filter { it.value.startsWith(prefix) }
            .mapNotNull { e -> values[e.key]?.let { e.value.removePrefix(prefix) to it } }
}

/** resources.arsc decoder: resource id -> type/name, and simple default-config values. */
object Arsc {
    fun parse(a: ByteArray): ResTable? {
        try {
            val r = Rd(a)
            if (a.size < 12 || r.u16(0) != 0x0002) return null
            var p = r.u16(2)
            val end = minOf(r.i32(4), a.size)
            var global = arrayOf<String>()
            val names = HashMap<Int, String>()
            val values = HashMap<Int, String>()
            while (p + 8 <= end) {
                val t = r.u16(p); val sz = r.i32(p + 4)
                if (sz <= 0) break
                if (t == 0x0001) global = Axml.readPool(r, p)
                else if (t == 0x0200) {
                    try { pkg(r, a, p, sz, global, names, values) } catch (e: Throwable) { }
                }
                p += sz
            }
            return ResTable(names, values)
        } catch (e: Throwable) { return null }
    }

    private fun pkg(r: Rd, a: ByteArray, p: Int, size: Int, global: Array<String>,
                    names: HashMap<Int, String>, values: HashMap<Int, String>) {
        val hs = r.u16(p + 2)
        val pkgId = r.i32(p + 8)
        val types = Axml.readPool(r, p + r.i32(p + 268))
        val keys = Axml.readPool(r, p + r.i32(p + 276))
        var q = p + hs
        val end = minOf(p + size, a.size)
        while (q + 8 <= end) {
            val t = r.u16(q); val h = r.u16(q + 2); val sz = r.i32(q + 4)
            if (sz <= 0) break
            if (t == 0x0202) {
                try {
                    val id = r.u8(q + 8)
                    val flags = r.u8(q + 9)
                    val cnt = r.i32(q + 12)
                    val es = r.i32(q + 16)
                    val cfgSize = r.i32(q + 20)
                    var isDefault = true
                    for (k in 4 until minOf(cfgSize, 64)) if (r.u8(q + 20 + k) != 0) { isDefault = false; break }
                    val typeName = types.getOrElse(id - 1) { "?" }
                    val sparse = (flags and 1) != 0
                    for (i in 0 until cnt) {
                        val idx: Int; val off: Int
                        if (sparse) { val e = r.i32(q + h + 4 * i); idx = e and 0xffff; off = (e ushr 16) * 4 }
                        else { idx = i; off = r.i32(q + h + 4 * i); if (off == -1) continue }
                        val e = q + es + off
                        if (e + 16 > a.size) continue
                        val eflags = r.u16(e + 2)
                        val key = r.i32(e + 4)
                        val resId = (pkgId shl 24) or (id shl 16) or idx
                        if (!names.containsKey(resId)) names[resId] = typeName + "/" + keys.getOrElse(key) { "?" }
                        if ((eflags and 1) == 0) {
                            val vt = r.u8(e + 11); val vd = r.i32(e + 12)
                            val s: String? = when (vt) {
                                0x03 -> global.getOrElse(vd) { "" }
                                0x01 -> "@0x%08x".format(vd)
                                0x10 -> vd.toString()
                                0x12 -> if (vd != 0) "true" else "false"
                                0x05 -> Axml.dim(vd)
                                0x04 -> java.lang.Float.intBitsToFloat(vd).toString()
                                in 0x1c..0x1f -> "#%08x".format(vd)
                                else -> null
                            }
                            if (s != null && (isDefault || !values.containsKey(resId))) values[resId] = s
                        }
                    }
                } catch (e: Throwable) { }
            }
            q += sz
        }
    }
}

class DexData(
    val classes: List<String>, val supers: Map<String, String>,
    val methods: Map<String, Set<String>>, val strings: List<String>, val methodCount: Int
)

/** Minimal DEX reader: strings, types, class defs, method refs. */
object Dex {
    fun parse(a: ByteArray): DexData? {
        if (a.size < 112) return null
        val r = Rd(a)
        val strN = r.i32(56); val strOff = r.i32(60)
        val typN = r.i32(64); val typOff = r.i32(68)
        val mN = r.i32(88); val mOff = r.i32(92)
        val cN = r.i32(96); val cOff = r.i32(100)
        val strings = ArrayList<String>(strN)
        for (i in 0 until strN) {
            var p = r.i32(strOff + 4 * i)
            try {
                while ((a[p].toInt() and 0x80) != 0) p++
                p++
                val s = p
                while (a[p].toInt() != 0) p++
                strings.add(String(a, s, p - s, Charsets.UTF_8))
            } catch (e: Throwable) { strings.add("") }
        }
        val types = Array(typN) { strings.getOrElse(r.i32(typOff + 4 * it)) { "" } }
        val methods = HashMap<String, HashSet<String>>()
        for (i in 0 until mN) {
            val cls = types.getOrElse(r.u16(mOff + 8 * i)) { "" }
            val name = strings.getOrElse(r.i32(mOff + 8 * i + 4)) { "" }
            methods.getOrPut(cls) { HashSet() }.add(name)
        }
        val classes = ArrayList<String>(cN)
        val supers = HashMap<String, String>()
        for (i in 0 until cN) {
            val c = types.getOrElse(r.i32(cOff + 32 * i)) { "" }
            classes.add(c)
            val si = r.i32(cOff + 32 * i + 8)
            if (si >= 0) supers[c] = types.getOrElse(si) { "" }
        }
        return DexData(classes, supers, methods, strings, mN)
    }
}
