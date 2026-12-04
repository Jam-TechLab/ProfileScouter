/*
 * 認識結果からプロフィールの表示内容を作り、人物の横に表示するARカードを描画する。
 */
package com.example.profilescouter.ui.scouter

import com.example.profilescouter.model.FaceRecognitionResult

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache

internal data class ProfileCardContent(val badge: String, val name: String, val affiliation: String, val bio: String)

internal fun profileCardContent(number: Int, result: FaceRecognitionResult?, enabled: Boolean): ProfileCardContent = when {
    result?.matched == true -> ProfileCardContent(when {
        result.simpleProfile -> "PROFILE · 受信済み"
        else -> "MATCHED · 照合一致"
    },
        result.profile!!.displayName, result.profile.affiliation, result.profile.bio)
    result != null -> ProfileCardContent("UNKNOWN", "未登録の人物", "一致する登録情報がありません", "")
    else -> ProfileCardContent("FACE $number", "人物を検出", if (enabled) "プロフィールを確認中…" else "PC認識は停止中", "")
}

/** Camera-anchored card receives its semantic colors from the Material theme. */
internal data class ProfileCardStyle(val surface: Int, val onSurface: Int, val secondaryText: Int,
    val accent: Int, val nameSize: Float, val bodySize: Float, val labelSize: Float)

internal class ProfileCardRenderer(private val style: ProfileCardStyle) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private data class CardLayout(val lines: List<Pair<Float, StaticLayout>>, val height: Float,
        val footerY: Float?)
    private val cache = LruCache<Pair<ProfileCardContent, Boolean>, CardLayout>(32)
    private fun layout(text: String, size: Float, bold: Boolean = false, lines: Int = 1,
        color: Int = Color.WHITE): StaticLayout {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, textPaint, 288)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setLineSpacing(size * 0.2f, 1f)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
    }

    private fun cardLayout(content: ProfileCardContent, diagnostics: Boolean): CardLayout {
        val key = content to diagnostics
        cache[key]?.let { return it }
        val lines = mutableListOf<Pair<Float, StaticLayout>>()
        var top = 16f
        fun add(text: String, size: Float, color: Int, bold: Boolean = false, maxLines: Int = 1) {
            if (text.isBlank()) return
            val line = layout(text, size, bold, maxLines, color)
            lines += top to line
            top += line.height + 8f
        }
        if (diagnostics) add(content.badge, style.labelSize, style.accent)
        add(content.name, style.nameSize, style.onSurface, bold = true, maxLines = 2)
        add(content.affiliation, style.bodySize, style.secondaryText)
        add(content.bio, style.bodySize, style.onSurface, maxLines = 3)
        val footerY = if (diagnostics || content.bio.isNotBlank()) top + style.labelSize else null
        return CardLayout(lines, (footerY ?: (top - 8f)) + 16f, footerY).also { cache.put(key, it) }
    }

    fun height(content: ProfileCardContent, diagnostics: Boolean) = cardLayout(content, diagnostics).height

    fun draw(canvas: Canvas, content: ProfileCardContent, debug: String?) {
        val card = cardLayout(content, debug != null)
        paint.style = Paint.Style.FILL
        paint.color = style.surface
        canvas.drawRoundRect(0f, 0f, 320f, card.height, 12f, 12f, paint)
        card.lines.forEach { (top, text) ->
            val saved = canvas.save()
            canvas.translate(16f, top)
            text.draw(canvas)
            canvas.restoreToCount(saved)
        }
        card.footerY?.let { footerY ->
            paint.color = style.secondaryText
            paint.textSize = style.labelSize
            canvas.drawText(listOfNotNull(debug, if (content.bio.isNotBlank()) "タップして全文" else null).joinToString(" · "), 16f, footerY, paint)
        }
    }
}
