package com.example.agent

import android.content.Context
import org.json.JSONArray
import java.io.File

object Store {
    private fun dir(c: Context) = File(c.filesDir, "chats").apply { mkdirs() }
    fun newId() = System.currentTimeMillis().toString()
    fun save(c: Context, id: String, h: JSONArray) { File(dir(c), "$id.json").writeText(h.toString()) }
    fun load(c: Context, id: String) = JSONArray(File(dir(c), "$id.json").readText())
    fun delete(c: Context, id: String) { File(dir(c), "$id.json").delete() }
    fun clear(c: Context) { dir(c).listFiles()?.forEach { it.delete() } }

    fun list(c: Context): List<Pair<String, String>> =
        dir(c).listFiles()?.sortedByDescending { it.lastModified() }?.map { f ->
            val title = try {
                val a = JSONArray(f.readText()); var t = "대화"
                for (i in 0 until a.length()) {
                    val m = a.getJSONObject(i)
                    if (m.optString("role") == "user") { t = m.optString("content").take(30); break }
                }
                t
            } catch (e: Exception) { "대화" }
            f.nameWithoutExtension to title
        } ?: emptyList()

    private fun mp(c: Context) = c.getSharedPreferences("mem", Context.MODE_PRIVATE)
    fun remember(c: Context, k: String, v: String) { mp(c).edit().putString(k, v).apply() }
    fun forget(c: Context, k: String) { mp(c).edit().remove(k).apply() }
    fun memory(c: Context): String {
        val all = mp(c).all
        return if (all.isEmpty()) "" else "\n\n[사용자에 대해 기억하는 것]\n" + all.entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
    }
}
