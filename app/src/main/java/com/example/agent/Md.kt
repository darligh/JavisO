package com.example.agent

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

object Md {
    private const val F = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(src: String, codeBg: Int): CharSequence {
        val sb = SpannableStringBuilder()
        var inCode = false
        for (line in src.split("\n")) {
            if (line.trimStart().startsWith("```")) { inCode = !inCode; continue }
            val start = sb.length
            if (inCode) {
                sb.append(line).append("\n")
                sb.setSpan(TypefaceSpan("monospace"), start, sb.length, F)
                sb.setSpan(BackgroundColorSpan(codeBg), start, sb.length, F)
                continue
            }
            var l = line
            var head = false
            if (l.startsWith("#")) { l = l.trimStart('#').trim(); head = true }
            else if (l.startsWith("- ") || l.startsWith("* ")) l = "• " + l.substring(2)
            sb.append(l).append("\n")
            if (head) {
                sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, F)
                sb.setSpan(RelativeSizeSpan(1.15f), start, sb.length, F)
            }
        }
        inline(sb, Regex("\\*\\*(.+?)\\*\\*")) { listOf(StyleSpan(Typeface.BOLD)) }
        inline(sb, Regex("`([^`\n]+)`")) { listOf(TypefaceSpan("monospace"), BackgroundColorSpan(codeBg)) }
        while (sb.isNotEmpty() && sb[sb.length - 1] == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    private fun inline(sb: SpannableStringBuilder, re: Regex, mk: () -> List<Any>) {
        for (m in re.findAll(sb.toString()).toList().reversed()) {
            val g = m.groupValues[1]
            sb.replace(m.range.first, m.range.last + 1, g)
            mk().forEach { sb.setSpan(it, m.range.first, m.range.first + g.length, F) }
        }
    }
}
