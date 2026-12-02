package com.example.agent

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Provider(val name: String, val url: String, val key: String, val model: String)
class HttpErr(msg: String) : RuntimeException(msg)

object Llm {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()
    val JSON = "application/json".toMediaType()

    private fun req(p: Provider, messages: JSONArray, tools: JSONArray?, stream: Boolean): Request {
        val body = JSONObject().put("model", p.model).put("messages", messages)
        if (tools != null && tools.length() > 0) body.put("tools", tools)
        if (stream) body.put("stream", true)
        val rb = Request.Builder().url(p.url)
        if (p.key.isNotBlank()) rb.header("Authorization", "Bearer ${p.key}")
        return rb.post(body.toString().toRequestBody(JSON)).build()
    }

    fun chat(p: Provider, messages: JSONArray, tools: JSONArray?): JSONObject {
        http.newCall(req(p, messages, tools, false)).execute().use { r ->
            val s = r.body?.string() ?: ""
            if (!r.isSuccessful) throw HttpErr("${p.name} ${r.code}: ${s.take(200)}")
            return JSONObject(s).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        }
    }

    private class Call(var id: String, var name: String) {
        var extra: JSONObject? = null
        val args = StringBuilder()
    }

    fun stream(p: Provider, messages: JSONArray, tools: JSONArray?, onText: (String) -> Unit): JSONObject {
        http.newCall(req(p, messages, tools, true)).execute().use { r ->
            if (!r.isSuccessful) throw HttpErr("${p.name} ${r.code}: ${(r.body?.string() ?: "").take(200)}")
            val content = StringBuilder()
            val calls = ArrayList<Call>()
            val src = r.body!!.source()
            var last = 0L
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val d = line.substring(5).trim()
                if (d == "[DONE]") break
                val delta = JSONObject(d).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: continue
                val c = delta.optString("content", "")
                if (c.isNotEmpty() && c != "null") {
                    content.append(c)
                    val now = System.currentTimeMillis()
                    if (now - last > 60) { last = now; onText(content.toString()) }
                }
                val tcs = delta.optJSONArray("tool_calls") ?: continue
                for (i in 0 until tcs.length()) {
                    val tc = tcs.getJSONObject(i)
                    val f = tc.optJSONObject("function")
                    val name = f?.optString("name", "") ?: ""
                    if (name.isNotEmpty()) {
                        calls.add(Call(tc.optString("id", "").ifEmpty { "call_${calls.size}" }, name))
                    }
                    val cur = calls.lastOrNull() ?: continue
                    tc.optJSONObject("extra_content")?.let { cur.extra = it }
                    val a = f?.optString("arguments", "") ?: ""
                    if (a.isNotEmpty() && a != "null") cur.args.append(a)
                }
            }
            if (content.isNotEmpty()) onText(content.toString())
            val msg = JSONObject().put("role", "assistant")
            msg.put("content", if (content.isEmpty()) JSONObject.NULL else content.toString())
            if (calls.isNotEmpty()) {
                val arr = JSONArray()
                calls.forEach { c ->
                    val o = JSONObject().put("id", c.id).put("type", "function")
                        .put("function", JSONObject().put("name", c.name).put("arguments", c.args.toString().ifBlank { "{}" }))
                    c.extra?.let { o.put("extra_content", it) }
                    arr.put(o)
                }
                msg.put("tool_calls", arr)
            }
            return msg
        }
    }
}
