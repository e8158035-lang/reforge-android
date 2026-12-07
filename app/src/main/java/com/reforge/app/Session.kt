package com.reforge.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Evt(val t: Long, val type: String, val screen: String, val id: String?, val text: String?, val desc: String?, val cls: String?)
class Snap(val t: Long, val screen: String, val lines: List<String>)

class Session(val pkg: String, val startedAt: Long) {
    val events = ArrayList<Evt>()
    val snaps = ArrayList<Snap>()
    var durationMs = 0L

    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", pkg); put("startedAt", startedAt); put("durationMs", durationMs)
        put("events", JSONArray().also { a -> events.forEach { e -> a.put(JSONObject().apply {
            put("t", e.t); put("type", e.type); put("screen", e.screen); put("id", e.id ?: ""); put("text", e.text ?: "")
            put("desc", e.desc ?: ""); put("cls", e.cls ?: "") }) } })
        put("snaps", JSONArray().also { a -> snaps.forEach { s -> a.put(JSONObject().apply {
            put("t", s.t); put("screen", s.screen); put("lines", JSONArray(s.lines)) }) } })
    }

    companion object {
        fun fromJson(o: JSONObject): Session {
            val s = Session(o.getString("pkg"), o.getLong("startedAt"))
            s.durationMs = o.optLong("durationMs")
            val ea = o.optJSONArray("events") ?: JSONArray()
            for (i in 0 until ea.length()) {
                val e = ea.getJSONObject(i)
                s.events.add(Evt(e.getLong("t"), e.getString("type"), e.optString("screen"), e.optString("id").ifEmpty { null },
                    e.optString("text").ifEmpty { null }, e.optString("desc").ifEmpty { null }, e.optString("cls").ifEmpty { null }))
            }
            val sa = o.optJSONArray("snaps") ?: JSONArray()
            for (i in 0 until sa.length()) {
                val sn = sa.getJSONObject(i); val la = sn.getJSONArray("lines")
                s.snaps.add(Snap(sn.getLong("t"), sn.optString("screen"), List(la.length()) { la.getString(it) }))
            }
            return s
        }
    }
}

object SessionStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "sessions").also { it.mkdirs() }
    fun save(ctx: Context, s: Session) {
        try { File(dir(ctx), "${s.pkg}_${s.startedAt}.json").writeText(s.toJson().toString()) } catch (e: Throwable) { }
    }
    fun list(ctx: Context, pkg: String): List<Pair<File, Session>> =
        (dir(ctx).listFiles() ?: emptyArray()).filter { it.name.startsWith(pkg + "_") }.sortedBy { it.name }
            .mapNotNull { f -> try { f to Session.fromJson(JSONObject(f.readText())) } catch (e: Throwable) { null } }
}

object Recorder {
    var current by mutableStateOf<Session?>(null)
    var evtCount by mutableIntStateOf(0)
    var snapCount by mutableIntStateOf(0)
    val last = mutableStateListOf<String>()

    fun start(pkg: String) {
        current = Session(pkg, System.currentTimeMillis()); evtCount = 0; snapCount = 0; last.clear()
    }

    fun stop(ctx: Context): Session? {
        val s = current ?: return null
        current = null
        s.durationMs = System.currentTimeMillis() - s.startedAt
        SessionStore.save(ctx, s)
        return s
    }
}
