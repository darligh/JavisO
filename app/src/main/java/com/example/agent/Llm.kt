package com.example.agent

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Provider(val name: String, val url: String, val key: String, val model: String)

/** Groq, Gemini, Ollama 모두 OpenAI 호환 API라서 클라이언트 하나로 처리 */
object Llm {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    fun chat(p: Provider, messages: JSONArray, tools: JSONArray): JSONObject {
        val body = JSONObject().put("model", p.model).put("messages", messages).put("tools", tools)
        val rb = Request.Builder().url(p.url)
        if (p.key.isNotBlank()) rb.header("Authorization", "Bearer ${p.key}")
        rb.post(body.toString().toRequestBody("application/json".toMediaType()))
        http.newCall(rb.build()).execute().use { r ->
            val s = r.body?.string() ?: ""
            if (!r.isSuccessful) throw RuntimeException("${p.name} ${r.code}: ${s.take(200)}")
            return JSONObject(s).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        }
    }
}
