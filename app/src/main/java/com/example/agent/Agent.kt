package com.example.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SYSTEM = """당신은 안드로이드 폰에서 동작하는 고성능 자율 에이전트입니다.

[작업 방식]
- 복잡한 요청은 먼저 3~6줄의 번호 계획을 짧게 말한 뒤 도구로 실행하고, 끝에서 결과를 검증해 보고하세요.
- 도구가 실패하면 원인을 분석해 다른 방법으로 재시도하고, 3번 실패하면 상황을 사용자에게 보고하세요.

[도구 선택]
- 최신 정보·사실 확인: ask_google (출처를 함께 알려주세요). 단순 검색은 web_search, 페이지 본문은 http_get.
- 계산·데이터 분석·변환: code_interpreter. 앱/스크립트 개발·설치·실행·git: termux.
- 첨부 파일: 이미지·PDF·오디오는 analyze_file, 텍스트·docx·xlsx·pptx는 read_file 또는 analyze_file.
- 문서/표/PDF 제작: create_file (docx, xlsx, pdf, md 등) 후 결과 경로를 알려주세요.
- 사용자의 선호나 반복 정보를 알게 되면 remember로 저장하세요.
- 위험하거나 되돌릴 수 없는 작업은 실행 전에 무엇을 할지 짧게 설명하세요.

[화면 조작]
- open_app 후에는 screen으로 현재 화면을 확인하세요. 텍스트로 부족하면 look_screen으로 시각 확인하세요.
- 조작 후에는 반드시 screen으로 결과를 확인하고, 안 맞으면 다른 방법(좌표 tap, 스크롤 등)을 쓰세요.

[반복 작업 자동화]
- 같은 동작을 여러 번 해야 하면(예: 목록의 항목을 전부 삭제·취소·정리) 다음 순서로 하세요.
  1) screen/look_screen으로 화면 구조를 파악 2) click_text 등으로 한 번 직접 시험해 결과 확인
  3) 동작이 확인되면 run_macro로 반복 (delay_ms는 1200 이상, must_see로 종료 조건 지정)
- 한 번에 100회 이하로 나눠 실행하고 중간 진행 상황을 보고하세요.
- 계정(SNS 등) 관련 반복 작업은 본인 계정에서만 하고, 너무 빠르면 앱의 이용 제한이 걸릴 수 있음을 사용자에게 한 번 알려주세요.

답변은 한국어로 간결하게, 필요하면 마크다운(굵게, 목록, 코드블록)을 사용하세요."""

class Agent(
    private val ctx: Context,
    private val confirm: (String) -> Boolean,
    private val log: (String, String) -> Unit
) {
    private val history = JSONArray()
    var chatId = Store.newId()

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

    private fun friendly(e: Exception): String {
        val s = e.message ?: "알 수 없는 오류"
        val h = when {
            "429" in s -> "요청 한도 초과 — 잠시 후 다시 시도하거나 다른 모델을 쓰세요"
            "401" in s || "403" in s -> "API 키가 잘못됐거나 권한이 없습니다 (⚙에서 키 확인)"
            "404" in s -> "모델 이름을 찾을 수 없습니다 (⚙ → Gemini 모델 목록 불러오기)"
            "Failed to connect" in s -> "서버에 연결할 수 없습니다 (Ollama라면 ollama serve 실행 확인)"
            "Unable to resolve host" in s || "timeout" in s.lowercase() -> "네트워크 연결을 확인하세요"
            else -> ""
        }
        return if (h.isEmpty()) s.take(160) else "$h\n(${s.take(70)})"
    }

    private fun call(ps: List<Provider>): JSONObject {
        var last: Exception? = null
        for (p in ps) {
            try { return Llm.stream(p, history, Tools.defs) { log("stream", it) } }
            catch (e: HttpErr) { last = e; log("warn", "⚠ ${friendly(e)}"); continue }
            catch (e: Exception) { log("reset", "") }
            try { return Llm.chat(p, history, Tools.defs) }
            catch (e: Exception) { last = e; log("warn", "⚠ ${friendly(e)}") }
        }
        throw last ?: RuntimeException("사용 가능한 제공자가 없습니다. 설정(⚙)에서 키를 입력하세요.")
    }

    /** 대화가 너무 길어지면 오래된 부분을 요약으로 교체 */
    private fun compact(ps: List<Provider>) {
        if (history.toString().length < 70000) return
        var keepFrom = -1
        var acc = 0
        for (i in history.length() - 1 downTo 1) {
            acc += history.getJSONObject(i).toString().length
            if (acc > 25000 && history.getJSONObject(i).optString("role") == "user") { keepFrom = i; break }
        }
        if (keepFrom <= 1) return
        val old = StringBuilder()
        for (i in 1 until keepFrom) {
            val m = history.getJSONObject(i)
            val c = m.optString("content", "")
            if (c.isNotBlank() && c != "null") old.append(m.optString("role")).append(": ").append(c.take(1500)).append("\n")
        }
        val req = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "아래 대화를 핵심만 한국어로 요약하세요: 사용자의 목표, 결정사항, 만든 파일과 경로, 남은 일. 600자 이내."))
            .put(JSONObject().put("role", "user").put("content", old.toString().take(30000)))
        for (p in ps) {
            try {
                val s = Llm.chat(p, req, null).optString("content", "")
                if (s.isNotBlank() && s != "null") {
                    val keep = ArrayList<JSONObject>()
                    for (i in keepFrom until history.length()) keep.add(history.getJSONObject(i))
                    val sys = history.getJSONObject(0)
                    while (history.length() > 0) history.remove(0)
                    history.put(sys)
                    history.put(JSONObject().put("role", "user").put("content", "[이전 대화 요약]\n$s"))
                    keep.forEach { history.put(it) }
                    log("tool", "긴 대화를 요약해 정리했어요")
                    return
                }
            } catch (e: Exception) {}
        }
    }

    private fun prep() {
        Run.cancelled = false
        Run.approved.clear()
        Run.status = ""
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm (E)", Locale.KOREA).format(Date())
        history.getJSONObject(0).put("content", SYSTEM + Store.memory(ctx) + "\n\n현재 시각: $now")
    }

    fun run(text: String, ps: List<Provider>) {
        prep()
        history.put(JSONObject().put("role", "user").put("content", text))
        loop(ps)
    }

    /** 마지막 사용자 메시지부터 다시 생성 */
    fun rerun(ps: List<Provider>): Boolean {
        var idx = -1
        for (i in history.length() - 1 downTo 1) {
            if (history.getJSONObject(i).optString("role") == "user") { idx = i; break }
        }
        if (idx < 1) return false
        while (history.length() > idx + 1) history.remove(history.length() - 1)
        prep()
        loop(ps)
        return true
    }

    private fun loop(ps: List<Provider>) {
        try {
            compact(ps)
            repeat(40) {
                if (Run.cancelled) { log("warn", "중단됨"); return }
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
                    Run.status = f.optString("name") + " 실행 중"
                    KeepAliveService.refresh(ctx)
                    val result = try {
                        Tools.exec(ctx, f.getString("name"), args, confirm) { log("tool", it) }
                    } catch (e: Exception) { "ERROR: ${e.message}" }
                    Regex("^\\[\\[FILE\\]\\](.+)").find(result)?.let { log("file", it.groupValues[1].trim()) }
                    history.put(
                        JSONObject().put("role", "tool").put("tool_call_id", c.optString("id"))
                            .put("content", result.replace("[[FILE]]", "").take(6000))
                    )
                }
            }
            log("warn", "(최대 단계에 도달해 중단)")
        } finally {
            try { Store.save(ctx, chatId, history) } catch (e: Exception) {}
        }
    }
}
