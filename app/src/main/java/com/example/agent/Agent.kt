package com.example.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SYSTEM = """당신은 안드로이드 폰에서 동작하는 자율 에이전트입니다.
도구(파일, 쉘, 앱 실행, 화면 읽기/조작, SMS, 연락처, 캘린더, 알림, 클립보드, 웹 검색)를 사용해 요청을 단계적으로 수행하세요.
화면을 조작하기 전에는 항상 screen 도구로 현재 화면을 확인하세요.
사용자의 선호나 반복적으로 필요한 정보를 알게 되면 remember 도구로 저장하세요.
위험하거나 되돌릴 수 없는 작업은 실행 전에 무엇을 할지 짧게 설명하세요.
답변은 한국어로 간결하게, 필요하면 마크다운(굵게, 목록, 코드블록)을 사용하세요."""

class Agent(
    private val ctx: Context,
    private val confirm: (String) -> Boolean,
    private val log: (String, String) -> Unit
) {
    private val history = JSONArray()
    var chatId = Store.newId()
    @Volatile var cancelled = false

    init { reset() }

    fun reset() {
        while (history.length() > 0) history.remove(0)
        history.put(JSONObject().put("role", "system").put("content", SYSTEM))
    }

    fun load(a: JSONArray) {
        reset()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            if (m.optString("role") != "system") history.put(m)
        }
    }

    private fun call(ps: List<Provider>): JSONObject {
        var last: Exception? = null
        for (p in ps) {
            try { return Llm.chat(p, history, Tools.defs) }
            catch (e: Exception) { last = e; log("warn", "⚠ ${e.message?.take(160)}") }
        }
        throw last ?: RuntimeException("사용 가능한 제공자가 없습니다. 설정(⚙)에서 키를 입력하세요.")
    }

    fun run(text: String, ps: List<Provider>) {
        cancelled = false
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm (E)", Locale.KOREA).format(Date())
        history.getJSONObject(0).put("content", SYSTEM + Store.memory(ctx) + "\n\n현재 시각: $now")
        history.put(JSONObject().put("role", "user").put("content", text))
        try {
            repeat(20) {
                if (cancelled) { log("warn", "중단됨"); return }
                val msg = call(ps)
                history.put(msg)
                val content = msg.optString("content", "")
                val calls = msg.optJSONArray("tool_calls")
                if (content.isNotBlank() && content != "null") log("ai", content)
                if (calls == null || calls.length() == 0) return
                for (i in 0 until calls.length()) {
                    val c = calls.getJSONObject(i)
                    val f = c.getJSONObject("function")
                    val args = try { JSONObject(f.optString("arguments", "{}").ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                    val result = try {
                        Tools.exec(ctx, f.getString("name"), args, confirm) { log("tool", it) }
                    } catch (e: Exception) { "ERROR: ${e.message}" }
                    history.put(
                        JSONObject().put("role", "tool").put("tool_call_id", c.optString("id"))
                            .put("content", result.take(6000))
                    )
                }
            }
            log("warn", "(최대 단계에 도달해 중단)")
        } finally {
            try { Store.save(ctx, chatId, history) } catch (e: Exception) {}
        }
    }
}
