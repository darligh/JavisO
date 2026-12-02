package com.example.agent

import android.content.Context
import android.util.Base64
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Gemini {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    fun model(ctx: Context): String = prefs(ctx).getString("gemini_model", "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite"

    private fun call(ctx: Context, path: String, body: JSONObject?): JSONObject {
        val key = prefs(ctx).getString("gemini_key", "") ?: ""
        if (key.isBlank()) throw RuntimeException("Gemini API 키가 필요합니다 (설정 ⚙)")
        val rb = Request.Builder().url("$BASE/$path").header("x-goog-api-key", key)
        if (body != null) rb.post(body.toString().toRequestBody(Llm.JSON))
        Llm.http.newCall(rb.build()).execute().use { r ->
            val s = r.body?.string() ?: ""
            if (!r.isSuccessful) throw RuntimeException("Gemini ${r.code}: ${s.take(250)}")
            return JSONObject(s)
        }
    }

    private fun gen(ctx: Context, parts: JSONArray, tool: JSONObject?): String {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (tool != null) body.put("tools", JSONArray().put(tool))
        val resp = call(ctx, "models/${model(ctx)}:generateContent", body)
        val cand = resp.optJSONArray("candidates")?.optJSONObject(0) ?: return "응답 없음: ${resp.toString().take(300)}"
        val ps = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until ps.length()) {
            val p = ps.getJSONObject(i)
            val t = p.optString("text", "")
            if (t.isNotEmpty()) sb.append(t)
            p.optJSONObject("executableCode")?.let { sb.append("\n```python\n${it.optString("code")}\n```\n") }
            p.optJSONObject("codeExecutionResult")?.let { sb.append("\n[실행 결과]\n${it.optString("output")}\n") }
        }
        val chunks = cand.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
        if (chunks != null && chunks.length() > 0) {
            sb.append("\n\n[출처]\n")
            for (i in 0 until minOf(chunks.length(), 6)) {
                val w = chunks.getJSONObject(i).optJSONObject("web") ?: continue
                sb.append("- ${w.optString("title")} ${w.optString("uri")}\n")
            }
        }
        return sb.toString().ifBlank { "빈 응답" }
    }

    private fun text(s: String) = JSONObject().put("text", s)
    private fun inline(b: ByteArray, mime: String) = JSONObject().put(
        "inlineData", JSONObject().put("mimeType", mime).put("data", Base64.encodeToString(b, Base64.NO_WRAP))
    )

    fun ask(ctx: Context, q: String) = gen(ctx, JSONArray().put(text(q)), JSONObject().put("googleSearch", JSONObject()))
    fun code(ctx: Context, task: String) = gen(ctx, JSONArray().put(text(task)), JSONObject().put("codeExecution", JSONObject()))
    fun image(ctx: Context, bytes: ByteArray, mime: String, q: String) =
        gen(ctx, JSONArray().put(inline(bytes, mime)).put(text(q)), null)

    fun analyze(ctx: Context, path: String, q: String): String {
        val f = File(path)
        if (!f.exists()) return "파일 없음: $path"
        FileMaker.extract(f)?.let { return gen(ctx, JSONArray().put(text("$q\n\n[파일 내용]\n${it.take(60000)}")), null) }
        val mime = Tools.mimeOf(f)
        if (mime.startsWith("text/") || mime == "application/json")
            return gen(ctx, JSONArray().put(text("$q\n\n[파일 내용]\n${f.readText().take(100000)}")), null)
        if (f.length() > 18_000_000) return "파일이 너무 큽니다 (18MB 이하만 가능)"
        return gen(ctx, JSONArray().put(inline(f.readBytes(), mime)).put(text(q)), null)
    }

    fun models(ctx: Context): List<String> {
        val a = call(ctx, "models?pageSize=200", null).optJSONArray("models") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            val meths = m.optJSONArray("supportedGenerationMethods") ?: continue
            for (j in 0 until meths.length()) if (meths.getString(j) == "generateContent") {
                out.add(m.getString("name").removePrefix("models/")); break
            }
        }
        return out
    }
}
