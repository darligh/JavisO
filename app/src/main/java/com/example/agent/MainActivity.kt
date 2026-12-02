package com.example.agent

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import java.io.File
import java.util.concurrent.CountDownLatch

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var agent: Agent
    private lateinit var msgs: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var empty: View
    private lateinit var input: EditText
    private lateinit var sendBtn: TextView
    private lateinit var modeChip: TextView
    private lateinit var a11y: TextView
    private lateinit var attachBar: TextView
    private var thinking: View? = null
    private var thinkAnim: ObjectAnimator? = null
    private var streamTv: TextView? = null
    private var streamRow: View? = null
    private var pendingPath: String? = null
    private var pendingName = ""
    private var pendingMime = ""
    @Volatile private var busy = false

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun col(id: Int) = getColor(id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        agent = Agent(applicationContext, { m -> confirm(m) }, { k, t -> runOnUiThread { show(k, t) } })
        requestPermissions(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR), 1)
        buildUi()
        newChat()
    }

    override fun onResume() {
        super.onResume()
        a11y.text = if (AgentService.inst != null) "● 접근성 연결됨" else "○ 접근성 꺼짐 — 눌러서 켜기"
    }

    // ---------- UI ----------
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.c_bg)) }

        fun icon(t: String, f: () -> Unit) = TextView(this).apply {
            text = t; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(col(R.color.c_text)); setOnClickListener { f() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(4)) }
        top.addView(icon("☰") { historyDialog() })
        modeChip = TextView(this).apply {
            textSize = 18f; setTextColor(col(R.color.c_text)); setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { modeMenu(it) }
        }
        top.addView(modeChip)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(icon("✎") { newChat() })
        top.addView(icon("⚙") { settings() })
        root.addView(top)

        val frame = FrameLayout(this)
        msgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(16)) }
        scroll = ScrollView(this).apply { addView(msgs); isVerticalScrollBarEnabled = false }
        frame.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = buildEmpty()
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f))

        attachBar = TextView(this).apply {
            textSize = 13f; setTextColor(col(R.color.c_accent)); visibility = View.GONE
            setPadding(dp(20), dp(4), dp(20), dp(4))
            setOnClickListener { pendingPath = null; visibility = View.GONE }
        }
        root.addView(attachBar)

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(col(R.color.c_surface), 28)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        bar.addView(icon("📎") { pickFile() })
        input = EditText(this).apply {
            background = null; hint = "Phone Agent에게 물어보기"
            setHintTextColor(col(R.color.c_sub)); setTextColor(col(R.color.c_text)); textSize = 16f
            maxLines = 5; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        bar.addView(input, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(icon("🎤") { listen() })
        sendBtn = TextView(this).apply {
            text = "↑"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(col(R.color.c_on_accent)); background = shape(col(R.color.c_accent), 22)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { onSend(null) }
        }
        bar.addView(sendBtn)
        root.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(12), dp(4), dp(12), dp(12)) })
        setContentView(root)
        updateChip()
    }

    private fun buildEmpty(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM
            setPadding(dp(24), 0, dp(24), dp(16))
        }
        val hi = TextView(this).apply { text = "안녕하세요"; textSize = 36f; typeface = Typeface.DEFAULT_BOLD }
        hi.paint.shader = LinearGradient(
            0f, 0f, hi.paint.measureText("안녕하세요") * 1.2f, 0f,
            intArrayOf(0xFF4285F4.toInt(), 0xFF9B72CB.toInt(), 0xFFD96570.toInt()), null, Shader.TileMode.CLAMP
        )
        box.addView(hi)
        box.addView(TextView(this).apply { text = "무엇을 도와드릴까요?"; textSize = 26f; setTextColor(col(R.color.c_sub)) })
        box.addView(View(this), LinearLayout.LayoutParams(1, dp(24)))
        listOf(
            "🔎 오늘 주요 뉴스 검색해서 요약해줘", "📝 월별 가계부 표를 엑셀 파일로 만들어줘",
            "👀 지금 화면 보고 설명해줘", "🔋 배터리와 저장공간 확인해줘", "📅 이번 주 일정 알려줘"
        ).forEach { s ->
            val c = TextView(this).apply {
                text = s; textSize = 15f; setTextColor(col(R.color.c_text))
                background = shape(col(R.color.c_surface), 16); setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { onSend(s.substring(2).trim()) }
            }
            box.addView(c, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        }
        a11y = TextView(this).apply {
            textSize = 13f; setTextColor(col(R.color.c_sub)); setPadding(0, dp(16), 0, 0)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        box.addView(a11y)
        return box
    }

    private fun row(v: View, gravity: Int = Gravity.START) = LinearLayout(this).apply {
        this.gravity = gravity; setPadding(0, dp(6), 0, dp(6)); addView(v)
    }

    private fun aiBody() = TextView(this).apply {
        textSize = 16f; setTextColor(col(R.color.c_text)); setLineSpacing(0f, 1.2f); setTextIsSelectable(true)
    }

    private fun aiRow(body: TextView): View = LinearLayout(this).apply {
        setPadding(0, dp(8), 0, dp(8))
        addView(TextView(this@MainActivity).apply {
            text = "✦"; textSize = 18f; setTextColor(col(R.color.c_accent)); setPadding(0, 0, dp(10), 0)
        })
        addView(body, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    private fun toBottom() { scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } }

    private fun show(kind: String, msg: String) {
        empty.visibility = View.GONE
        when (kind) {
            "stream" -> {
                removeThinking()
                if (streamTv == null) {
                    val tv = aiBody(); streamTv = tv; streamRow = aiRow(tv); msgs.addView(streamRow)
                }
                streamTv?.text = msg
                toBottom(); return
            }
            "reset" -> {
                streamRow?.let { msgs.removeView(it) }; streamTv = null; streamRow = null
                if (busy) { removeThinking(); addThinking() }
                return
            }
            "ai" -> if (streamTv != null) {
                streamTv?.text = Md.render(msg, col(R.color.c_bubble))
                streamTv = null; streamRow = null
                if (busy) { removeThinking(); addThinking() }
                toBottom(); return
            }
        }
        removeThinking()
        val v: View = when (kind) {
            "user" -> row(TextView(this).apply {
                text = msg; textSize = 16f; setTextColor(col(R.color.c_text))
                background = shape(col(R.color.c_bubble), 20)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                maxWidth = (resources.displayMetrics.widthPixels * 0.8).toInt()
            }, Gravity.END)
            "ai" -> aiRow(aiBody().apply { text = Md.render(msg, col(R.color.c_bubble)) })
            "file" -> row(TextView(this).apply {
                text = "📄 ${File(msg).name}   열기 · 공유"; textSize = 14f; setTextColor(col(R.color.c_accent))
                background = shape(col(R.color.c_surface), 16); setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { fileDialog(msg) }
            })
            else -> row(TextView(this).apply {
                text = if (kind == "tool") "⚙ $msg" else msg
                textSize = 12f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (kind == "tool") col(R.color.c_sub) else 0xFFD93025.toInt())
                background = shape(col(R.color.c_surface), 12); setPadding(dp(10), dp(5), dp(10), dp(5))
            })
        }
        msgs.addView(v)
        if (busy) addThinking()
        toBottom()
    }

    private fun fileDialog(path: String) {
        AlertDialog.Builder(this).setTitle(File(path).name)
            .setItems(arrayOf("열기", "공유")) { _, i ->
                try { Tools.openFile(this, path, i == 1) }
                catch (e: Exception) { Toast.makeText(this, "열 수 없습니다: ${e.message}", Toast.LENGTH_LONG).show() }
            }.show()
    }

    private fun addThinking() {
        val t = TextView(this).apply {
            text = "✦ 생각 중…"; textSize = 15f; setTextColor(col(R.color.c_accent)); setPadding(0, dp(8), 0, dp(8))
        }
        thinkAnim = ObjectAnimator.ofFloat(t, "alpha", 1f, 0.3f).apply {
            duration = 700; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
        thinking = t; msgs.addView(t)
    }

    private fun removeThinking() {
        thinkAnim?.cancel(); thinkAnim = null
        thinking?.let { msgs.removeView(it) }; thinking = null
    }

    private fun setBusy(b: Boolean) {
        busy = b
        sendBtn.text = if (b) "■" else "↑"
        removeThinking()
        if (b && streamTv == null) addThinking()
    }

    // ---------- 동작 ----------
    private fun onSend(preset: String?) {
        if (busy) { agent.cancelled = true; return }
        var t = (preset ?: input.text.toString()).trim()
        val pp = pendingPath
        if (t.isEmpty() && pp == null) return
        if (t.isEmpty()) t = "첨부한 파일을 분석해줘"
        val shown = if (pp != null) "$t\n📎 $pendingName" else t
        val sent = if (pp != null) "$t\n\n[첨부 파일] $pp (형식: $pendingMime)" else t
        pendingPath = null; attachBar.visibility = View.GONE
        input.setText("")
        show("user", shown)
        val ps = providers()
        setBusy(true)
        Thread {
            try { agent.run(sent, ps) }
            catch (e: Exception) { runOnUiThread { show("warn", "오류: ${e.message}") } }
            finally { runOnUiThread { streamTv = null; streamRow = null; setBusy(false) } }
        }.start()
    }

    private fun newChat() {
        if (busy) return
        agent.chatId = Store.newId(); agent.reset()
        msgs.removeAllViews(); empty.visibility = View.VISIBLE
    }

    private fun openChat(id: String) {
        if (busy) return
        val h: JSONArray = Store.load(this, id)
        agent.chatId = id; agent.load(h)
        msgs.removeAllViews(); empty.visibility = View.GONE
        for (i in 0 until h.length()) {
            val m = h.getJSONObject(i)
            val c = m.optString("content", "")
            when (m.optString("role")) {
                "user" -> show("user", c)
                "assistant" -> {
                    if (c.isNotBlank() && c != "null") show("ai", c)
                    val tc = m.optJSONArray("tool_calls")
                    if (tc != null) for (j in 0 until tc.length()) {
                        val f = tc.getJSONObject(j).getJSONObject("function")
                        show("tool", "${f.optString("name")}  ${f.optString("arguments").take(120)}")
                    }
                }
            }
        }
    }

    private fun historyDialog() {
        val list = Store.list(this)
        if (list.isEmpty()) { Toast.makeText(this, "저장된 대화가 없습니다", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("대화 기록")
            .setItems(list.map { it.second }.toTypedArray()) { _, i -> openChat(list[i].first) }
            .setNeutralButton("전체 삭제") { _, _ -> Store.clear(this); newChat() }
            .setNegativeButton("닫기", null).show()
    }

    private fun updateChip() { modeChip.text = "✦ ${prefs.getString("mode", "자동")} ▾" }

    private fun modeMenu(v: View) {
        PopupMenu(this, v).apply {
            listOf("자동", "Groq", "Gemini", "Ollama").forEach { menu.add(it) }
            setOnMenuItemClickListener { prefs.edit().putString("mode", it.title.toString()).apply(); updateChip(); true }
            show()
        }
    }

    private fun providers(): List<Provider> {
        fun s(k: String, d: String) = prefs.getString(k, d) ?: d
        val all = linkedMapOf(
            "Groq" to Provider("Groq", "https://api.groq.com/openai/v1/chat/completions",
                s("groq_key", ""), s("groq_model", "llama-3.3-70b-versatile")),
            "Gemini" to Provider("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                s("gemini_key", ""), s("gemini_model", "gemini-3.5-flash-lite")),
            "Ollama" to Provider("Ollama", s("ollama_url", "http://127.0.0.1:11434").trimEnd('/') + "/v1/chat/completions",
                "", s("ollama_model", "qwen2.5:7b"))
        )
        val sel = prefs.getString("mode", "자동")
        return if (sel == "자동") all.values.filter { it.name == "Ollama" || it.key.isNotBlank() }
        else listOfNotNull(all[sel])
    }

    private fun listen() {
        try {
            startActivityForResult(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR"), 2
            )
        } catch (e: Exception) { show("warn", "음성 인식을 사용할 수 없습니다") }
    }

    private fun pickFile() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3)
        } catch (e: Exception) { show("warn", "파일 선택기를 열 수 없습니다") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) return
        if (req == 2) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { onSend(it) }
        } else if (req == 3) {
            val u = data?.data ?: return
            try {
                var name = "file"
                contentResolver.query(u, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0) name = c.getString(i)
                    }
                }
                val dir = File(cacheDir, "attach").apply { mkdirs() }
                val f = File(dir, name.replace("/", "_"))
                contentResolver.openInputStream(u)?.use { ins -> f.outputStream().use { ins.copyTo(it) } }
                pendingPath = f.absolutePath; pendingName = name
                pendingMime = contentResolver.getType(u) ?: "application/octet-stream"
                attachBar.text = "📎 $name  (탭하면 제거)"; attachBar.visibility = View.VISIBLE
            } catch (e: Exception) { show("warn", "첨부 실패: ${e.message}") }
        }
    }

    private fun settings() {
        val fields = listOf(
            "groq_key" to "Groq API 키", "groq_model" to "Groq 모델",
            "gemini_key" to "Gemini API 키", "gemini_model" to "Gemini 모델 (검색·분석에도 사용)",
            "ollama_url" to "Ollama 주소", "ollama_model" to "Ollama 모델"
        )
        val defaults = mapOf(
            "groq_model" to "llama-3.3-70b-versatile", "gemini_model" to "gemini-3.5-flash-lite",
            "ollama_url" to "http://127.0.0.1:11434", "ollama_model" to "qwen2.5:7b"
        )
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val edits = fields.map { (k, label) ->
            EditText(this).apply { hint = label; setSingleLine(); setText(prefs.getString(k, defaults[k] ?: "")) }
                .also { box.addView(it) }
        }
        val auto = CheckBox(this).apply { text = "위험 동작 자동 승인 (주의)"; isChecked = prefs.getBoolean("auto", false) }
        box.addView(auto)
        val save = {
            val e = prefs.edit()
            fields.forEachIndexed { i, f -> e.putString(f.first, edits[i].text.toString().trim()) }
            e.putBoolean("auto", auto.isChecked).apply()
        }
        fun act(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        box.addView(act("Gemini 모델 목록 불러오기") { save(); pickModel() })
        box.addView(act("Termux 연동 도움말") { termuxHelp() })
        box.addView(act("접근성 설정 열기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        box.addView(act("알림 접근 설정 열기") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        box.addView(act("모든 파일 접근 허용") {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        })
        AlertDialog.Builder(this).setTitle("설정").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("저장") { _, _ -> save() }.setNegativeButton("취소", null).show()
    }

    private fun pickModel() {
        Thread {
            try {
                val l = Gemini.models(applicationContext)
                runOnUiThread {
                    AlertDialog.Builder(this).setTitle("Gemini 모델 선택")
                        .setItems(l.toTypedArray()) { _, i ->
                            prefs.edit().putString("gemini_model", l[i]).apply()
                            Toast.makeText(this, "선택됨: ${l[i]}", Toast.LENGTH_SHORT).show()
                        }.show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "실패: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun termuxHelp() {
        val cmd = "mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties"
        AlertDialog.Builder(this).setTitle("Termux 연동")
            .setMessage(
                "1) Termux 설치 (F-Droid 또는 GitHub 릴리스 버전)\n" +
                    "2) Termux에서 아래 명령 실행 후 Termux를 완전히 종료하고 다시 실행\n$cmd\n" +
                    "3) Termux에서: pkg install python git nodejs\n" +
                    "4) 아래 '권한 요청'에서 허용 (앱 정보 → 권한에서도 가능)"
            )
            .setPositiveButton("권한 요청") { _, _ -> requestPermissions(arrayOf("com.termux.permission.RUN_COMMAND"), 9) }
            .setNeutralButton("명령 복사") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("cmd", cmd))
                Toast.makeText(this, "복사됨", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("닫기", null).show()
    }

    private fun confirm(msg: String): Boolean {
        if (prefs.getBoolean("auto", false)) return true
        val latch = CountDownLatch(1)
        var ok = false
        runOnUiThread {
            AlertDialog.Builder(this).setTitle("실행 허용?").setMessage(msg)
                .setPositiveButton("허용") { _, _ -> ok = true; latch.countDown() }
                .setNegativeButton("거부") { _, _ -> latch.countDown() }
                .setOnCancelListener { latch.countDown() }.show()
        }
        latch.await()
        return ok
    }
}
