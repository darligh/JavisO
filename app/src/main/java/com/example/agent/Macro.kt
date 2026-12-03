package com.example.agent

import android.content.Context
import org.json.JSONArray

/** LLM 호출 없이 화면 조작 묶음을 빠르게 반복 실행 (사람처럼 약간의 시간 편차 포함) */
object Macro {
    fun run(
        ctx: Context, svc: AgentService, stepsJson: String, repeat: Int,
        delayMs: Long, mustSee: String, log: (String) -> Unit
    ): String {
        val steps = try { JSONArray(stepsJson) } catch (e: Exception) {
            try { JSONArray(stepsJson.replace("'", "\"")) } catch (e2: Exception) { return "steps JSON 형식 오류: ${e2.message}" }
        }
        val total = repeat.coerceIn(1, 1000)
        val rnd = java.util.Random()
        fun nap(ms: Long) { Thread.sleep((ms * (0.75 + rnd.nextDouble() * 0.5)).toLong()) }
        var done = 0
        var streak = 0
        svc.showStop()
        try {
            for (n in 1..total) {
                if (Run.cancelled) return "중단됨 — ${done}회 완료"
                if (mustSee.isNotBlank() && !svc.hasText(mustSee)) return "'$mustSee'가 화면에 없어 종료 — ${done}회 완료"
                var ok = true
                for (i in 0 until steps.length()) {
                    if (Run.cancelled) break
                    val s = steps.getJSONObject(i)
                    val v = s.optString("v", "")
                    val r = try {
                        when (s.optString("a")) {
                            "click" -> svc.clickText(v).startsWith("클릭됨")
                            "tap" -> { val p = v.split(","); svc.tap(p[0].trim().toFloat(), p[1].trim().toFloat(), null) == "완료" }
                            "swipe" -> {
                                val p = v.split(",")
                                svc.tap(p[0].trim().toFloat(), p[1].trim().toFloat(), Pair(p[2].trim().toFloat(), p[3].trim().toFloat())) == "완료"
                            }
                            "scroll" -> svc.scrollForward()
                            "back" -> svc.press("back") == "완료"
                            "type" -> svc.typeText(v) == "입력됨"
                            "wait" -> { nap(v.toLongOrNull() ?: 800L); true }
                            else -> false
                        }
                    } catch (e: Exception) { false }
                    if (!r && !s.optBoolean("optional", false)) { ok = false; break }
                    nap(delayMs)
                }
                if (ok) { done++; streak = 0 } else {
                    streak++
                    if (streak >= 3) return "연속 3회 실패로 중단 — ${done}회 완료 (실패한 단계를 확인하세요)"
                }
                Run.status = "반복 $done/$total"
                svc.setStatus("$done/$total")
                KeepAliveService.refresh(ctx)
                if (done > 0 && done % 10 == 0) log("반복 $done/$total 완료")
            }
            return "완료 — ${done}/${total}회"
        } finally {
            svc.hideStop()
        }
    }
}
