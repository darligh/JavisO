package com.example.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.SmsManager
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object Tools {
    private val DANGEROUS = setOf("shell", "termux", "run_macro", "write_file", "send_sms", "click_text", "tap", "swipe", "type_text")

    private fun t(name: String, desc: String, vararg params: Pair<String, String>): JSONObject {
        val props = JSONObject()
        params.forEach { props.put(it.first, JSONObject().put("type", "string").put("description", it.second)) }
        val schema = JSONObject().put("type", "object").put("properties", props)
        if (params.isNotEmpty()) schema.put("required", JSONArray(params.map { it.first }))
        return JSONObject().put("type", "function").put(
            "function", JSONObject().put("name", name).put("description", desc).put("parameters", schema)
        )
    }

    val defs = JSONArray(
        listOf(
            t("ask_google", "구글 검색으로 최신 정보·사실을 확인하고 출처와 함께 답을 받음", "query" to "질문 또는 검색어"),
            t("web_search", "간단한 웹 검색(제목/URL/요약)", "query" to "검색어"),
            t("http_get", "URL 페이지 내용을 텍스트로 가져오기", "url" to "URL"),
            t("code_interpreter", "클라우드 파이썬 샌드박스에서 코드를 실행해 계산·데이터 분석·변환 수행", "task" to "수행할 작업(필요한 데이터 포함)"),
            t("termux", "폰의 Termux에서 bash 실행 (python, node, git, pip, pkg 등 사용 가능)", "cmd" to "bash 명령"),
            t("analyze_file", "이미지/PDF/오디오/문서/텍스트 파일을 분석하고 질문에 답함", "path" to "파일 경로", "question" to "질문"),
            t("look_screen", "현재 화면을 스크린샷으로 보고 설명/분석", "question" to "질문"),
            t("create_file", "파일 생성. 확장자로 형식 결정: docx/pdf(마크다운풍 텍스트), xlsx(CSV 입력, =로 시작하면 수식), md/txt/html/csv/py/json 등", "name" to "파일명(확장자 포함)", "content" to "내용"),
            t("open_file", "파일을 관련 앱으로 열기", "path" to "파일 경로"),
            t("share_file", "파일 공유 시트 열기", "path" to "파일 경로"),
            t("read_file", "파일 읽기 (txt/코드/docx/xlsx/pptx 지원)", "path" to "파일 경로"),
            t("write_file", "텍스트 파일 쓰기(덮어쓰기)", "path" to "파일 경로", "content" to "내용"),
            t("list_dir", "폴더 목록 보기", "path" to "폴더 경로 (예: /sdcard)"),
            t("shell", "앱 샌드박스 안에서 sh 명령 실행(제한적)", "cmd" to "실행할 명령"),
            t("open_url", "브라우저/앱에서 URL 열기", "url" to "URL"),
            t("list_apps", "설치된 앱 목록(이름: 패키지)"),
            t("open_app", "패키지명으로 앱 실행", "package" to "패키지명"),
            t("run_macro", "화면 조작 동작 묶음을 N번 빠르게 반복(LLM 호출 없이 실행). 반드시 먼저 click_text/screen으로 한 번 직접 시험해 동작을 확인한 뒤 사용. steps는 JSON 배열 문자열: [{\"a\":\"click\",\"v\":\"텍스트\"},{\"a\":\"tap\",\"v\":\"x,y\"},{\"a\":\"swipe\",\"v\":\"x1,y1,x2,y2\"},{\"a\":\"scroll\"},{\"a\":\"back\"},{\"a\":\"type\",\"v\":\"글\"},{\"a\":\"wait\",\"v\":\"800\"}]. 단계에 \"optional\":true를 넣으면 실패해도 계속. 시작 전 사용자 승인을 받음", "steps" to "JSON 배열 문자열", "repeat" to "반복 횟수(1~1000)", "delay_ms" to "단계 사이 대기 ms(1200 이상 권장)", "must_see" to "매 반복 시작 시 화면에 있어야 하는 텍스트(없으면 종료). 불필요하면 빈 문자열"),
            t("wait", "지정한 시간(ms) 대기. 앱 전환 직후 화면 로딩 대기에 사용", "ms" to "대기 시간(최대 10000)"),
            t("screen", "현재 화면의 텍스트·좌표·상태([click] [check] [scroll] [input]) 읽기"),
            t("click_text", "화면에서 해당 텍스트를 가진 요소 클릭", "text" to "텍스트"),
            t("tap", "화면 좌표 탭", "x" to "x좌표", "y" to "y좌표"),
            t("swipe", "스와이프(스크롤)", "x1" to "시작x", "y1" to "시작y", "x2" to "끝x", "y2" to "끝y"),
            t("type_text", "포커스된 입력창에 글자 입력", "text" to "입력할 텍스트"),
            t("press", "시스템 버튼", "key" to "back | home | recents | notifications"),
            t("send_sms", "문자 보내기", "number" to "전화번호", "text" to "내용"),
            t("find_contact", "연락처 검색", "name" to "이름 일부"),
            t("calendar_events", "앞으로 7일간의 캘린더 일정"),
            t("read_notifications", "최근 알림 읽기"),
            t("device_info", "기기 모델, 배터리, 저장공간, 현재 시각"),
            t("clipboard_get", "클립보드 내용 읽기"),
            t("clipboard_set", "클립보드에 복사", "text" to "복사할 텍스트"),
            t("remember", "사용자 정보를 장기 기억에 저장", "key" to "항목 이름", "value" to "내용"),
            t("forget", "장기 기억에서 삭제", "key" to "항목 이름")
        )
    )

    fun mimeOf(f: File): String {
        val ext = f.extension.lowercase()
        if (ext in setOf("md", "txt", "log", "py", "kt", "java", "js", "ts", "yaml", "yml", "sh", "c", "cpp", "h", "toml", "ini")) return "text/plain"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun openFile(ctx: Context, path: String, share: Boolean): String {
        val f = File(path)
        if (!f.exists()) return "파일 없음: $path"
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val mime = mimeOf(f)
        val i = if (share)
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null
            )
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "열림"
    }

    private fun strip(h: String) = h
        .replace(Regex("(?s)<(script|style)[^>]*>.*?</\\1>"), "")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'")
        .replace(Regex("\\s+"), " ").trim()

    fun exec(ctx: Context, name: String, a: JSONObject, confirm: (String) -> Boolean, log: (String) -> Unit): String {
        if (name in DANGEROUS && !confirm("$name\n$a")) return "사용자가 거부함"
        log("$name  ${a.toString().take(120)}")
        val svc = AgentService.inst
        if (!MainActivity.visible && name in setOf("click_text", "tap", "swipe", "type_text", "press", "open_app", "screen", "look_screen", "run_macro")) svc?.showStop()
        fun needSvc() = "접근성 서비스가 꺼져 있습니다. 앱 설정(⚙)에서 접근성을 켜 주세요."
        return when (name) {
            "ask_google" -> Gemini.ask(ctx, a.getString("query"))
            "code_interpreter" -> Gemini.code(ctx, a.getString("task"))
            "analyze_file" -> Gemini.analyze(ctx, a.getString("path"), a.optString("question", "내용을 분석해줘"))
            "look_screen" -> {
                if (svc == null) needSvc() else {
                    val img = svc.screenshot()
                    if (img == null) "스크린샷 실패(Android 11 이상 필요). screen 도구를 사용하세요."
                    else Gemini.image(ctx, img, "image/jpeg", a.optString("question", "화면을 설명해줘"))
                }
            }
            "termux" -> Termux.run(ctx, a.getString("cmd"))
            "create_file" -> FileMaker.create(ctx, a.getString("name"), a.getString("content"))
            "open_file" -> openFile(ctx, a.getString("path"), false)
            "share_file" -> openFile(ctx, a.getString("path"), true)
            "shell" -> {
                val p = ProcessBuilder("sh", "-c", a.getString("cmd")).redirectErrorStream(true).start()
                if (!p.waitFor(30, TimeUnit.SECONDS)) p.destroy()
                p.inputStream.bufferedReader().readText().ifBlank { "(출력 없음)" }
            }
            "read_file" -> {
                val f = File(a.getString("path"))
                (FileMaker.extract(f) ?: f.readText()).take(12000)
            }
            "write_file" -> {
                val f = File(a.getString("path")); f.parentFile?.mkdirs()
                f.writeText(a.getString("content")); "저장됨"
            }
            "list_dir" -> File(a.getString("path")).listFiles()
                ?.joinToString("\n") { (if (it.isDirectory) "[D] " else "    ") + it.name } ?: "접근 불가"
            "web_search" -> {
                val q = URLEncoder.encode(a.getString("query"), "UTF-8")
                val html = Llm.http.newCall(
                    Request.Builder().url("https://html.duckduckgo.com/html/?q=$q")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14)").build()
                ).execute().use { it.body?.string() ?: "" }
                val opt = RegexOption.DOT_MATCHES_ALL
                val links = Regex("class=\"result__a\" href=\"([^\"]+)\">(.*?)</a>", opt).findAll(html).toList()
                val snips = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", opt).findAll(html).toList()
                links.take(6).mapIndexed { i, m ->
                    val raw = m.groupValues[1]
                    val u = Regex("uddg=([^&]+)").find(raw)?.groupValues?.get(1)?.let { URLDecoder.decode(it, "UTF-8") } ?: raw
                    "${i + 1}. ${strip(m.groupValues[2])}\n$u\n${snips.getOrNull(i)?.let { strip(it.groupValues[1]) } ?: ""}"
                }.joinToString("\n\n").ifBlank { "결과 없음" }
            }
            "http_get" -> Llm.http.newCall(Request.Builder().url(a.getString("url")).build()).execute()
                .use { r -> val b = r.body?.string() ?: ""; (if (b.trimStart().startsWith("<")) strip(b) else b).take(10000) }
            "open_url" -> {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.getString("url"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "열림"
            }
            "list_apps" -> {
                val pm = ctx.packageManager
                val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(i, 0).joinToString("\n") { "${it.loadLabel(pm)}: ${it.activityInfo.packageName}" }
            }
            "open_app" -> {
                val i = ctx.packageManager.getLaunchIntentForPackage(a.getString("package"))
                if (i == null) "앱을 찾을 수 없음" else { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(1500); "실행됨" }
            }
            "run_macro" -> if (svc == null) needSvc() else Macro.run(
                ctx, svc, a.getString("steps"), a.optString("repeat", "1").toIntOrNull() ?: 1,
                a.optString("delay_ms", "1200").toLongOrNull() ?: 1200L, a.optString("must_see", ""), log
            )
            "wait" -> { Thread.sleep((a.optString("ms", "1000").toLongOrNull() ?: 1000L).coerceIn(0L, 10000L)); "대기 완료" }
            "screen" -> svc?.dump() ?: needSvc()
            "click_text" -> svc?.clickText(a.getString("text")) ?: needSvc()
            "tap" -> svc?.tap(a.getString("x").toFloat(), a.getString("y").toFloat(), null) ?: needSvc()
            "swipe" -> svc?.tap(
                a.getString("x1").toFloat(), a.getString("y1").toFloat(),
                Pair(a.getString("x2").toFloat(), a.getString("y2").toFloat())
            ) ?: needSvc()
            "type_text" -> svc?.typeText(a.getString("text")) ?: needSvc()
            "press" -> svc?.press(a.getString("key")) ?: needSvc()
            "send_sms" -> {
                ctx.getSystemService(SmsManager::class.java)
                    .sendTextMessage(a.getString("number"), null, a.getString("text"), null, null)
                "전송 요청됨"
            }
            "find_contact" -> {
                val sb = StringBuilder()
                ctx.contentResolver.query(
                    Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
                    "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%${a.getString("name")}%"), null
                )?.use { c -> while (c.moveToNext()) sb.append("${c.getString(0)}: ${c.getString(1)}\n") }
                sb.toString().ifBlank { "없음 (연락처 권한 확인)" }
            }
            "calendar_events" -> {
                val now = System.currentTimeMillis()
                val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
                ContentUris.appendId(b, now); ContentUris.appendId(b, now + 7 * 86400000L)
                val fmt = SimpleDateFormat("M/d(E) HH:mm", Locale.KOREA)
                val sb = StringBuilder()
                ctx.contentResolver.query(
                    b.build(),
                    arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.EVENT_LOCATION),
                    null, null, "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c -> while (c.moveToNext()) sb.append("${fmt.format(Date(c.getLong(1)))}  ${c.getString(0)} ${c.getString(2) ?: ""}\n") }
                sb.toString().ifBlank { "일정 없음 (또는 캘린더 권한 필요)" }
            }
            "read_notifications" ->
                if (!NotifService.on) "알림 접근이 꺼져 있습니다. 설정(⚙)에서 알림 접근을 켜 주세요."
                else NotifService.recent.take(30).joinToString("\n").ifBlank { "알림 없음" }
            "device_info" -> {
                val bm = ctx.getSystemService(BatteryManager::class.java)
                val st = Environment.getExternalStorageDirectory()
                "기기: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n" +
                    "배터리: ${bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%\n" +
                    "저장공간: 여유 ${"%.1f".format(st.freeSpace / 1e9)}GB / 전체 ${"%.1f".format(st.totalSpace / 1e9)}GB\n" +
                    "시각: ${SimpleDateFormat("yyyy-MM-dd HH:mm (E)", Locale.KOREA).format(Date())}"
            }
            "clipboard_get" -> {
                val cm = ctx.getSystemService(ClipboardManager::class.java)
                cm.primaryClip?.getItemAt(0)?.text?.toString() ?: "(비어 있음)"
            }
            "clipboard_set" -> {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("agent", a.getString("text"))); "복사됨"
            }
            "remember" -> { Store.remember(ctx, a.getString("key"), a.getString("value")); "기억함" }
            "forget" -> { Store.forget(ctx, a.getString("key")); "삭제함" }
            else -> "알 수 없는 도구: $name"
        }
    }
}
