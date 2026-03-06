package com.gemini.sibling.ui

import android.graphics.Color
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import java.util.regex.Pattern

object SyntaxHighlighter {

    private val COLOR_KEYWORD = Color.parseColor("#0033B3")  // Blue
    private val COLOR_STRING = Color.parseColor("#067D17")   // Green
    private val COLOR_NUMBER = Color.parseColor("#1750EB")   // Light Blue
    private val COLOR_COMMENT = Color.parseColor("#8C8C8C")  // Gray
    private val COLOR_ANNOTATION = Color.parseColor("#9E880D") // Yellowish/Brown

    // Simple Regex Patterns
    private val PATTERN_NUMBER = Pattern.compile("\\b\\d+\\b")
    private val PATTERN_STRING = Pattern.compile("\"(\\\\.|[^\"\\\\])*\"|'(\\\\.|[^'\\\\])*'")
    private val PATTERN_COMMENT = Pattern.compile("//.*|/\\*(.|\\n)*?\\*/|#.*")
    
    // Keywords for supported languages
    private val KEYWORDS_KOTLIN = arrayOf(
        "package", "import", "class", "interface", "fun", "val", "var", "if", "else", "for", "while", "return", "true", "false", "null", "this", "super", "object", "companion", "override", "private", "public", "protected", "internal", "data", "sealed", "enum", "when", "is", "in", "try", "catch", "finally", "throw"
    )

    private val KEYWORDS_JAVA = arrayOf(
        "package", "import", "class", "interface", "public", "private", "protected", "static", "final", "void", "int", "boolean", "if", "else", "for", "while", "return", "true", "false", "null", "new", "this", "super", "try", "catch", "finally", "throw", "throws", "extends", "implements"
    )

    private val KEYWORDS_JS = arrayOf(
        "function", "var", "let", "const", "if", "else", "for", "while", "return", "true", "false", "null", "undefined", "this", "new", "try", "catch", "finally", "throw", "class", "extends", "import", "export", "default", "async", "await"
    )

    private val KEYWORDS_RUBY = arrayOf(
        "def", "class", "module", "if", "else", "elsif", "end", "while", "for", "return", "true", "false", "nil", "self", "require", "include", "extend", "attr_accessor", "yield", "begin", "rescue", "ensure"
    )

    fun highlight(text: String, fileName: String): Spannable {
        val spannable = SpannableString(text)
        val extension = fileName.substringAfterLast('.', "").lowercase()

        val keywords = when (extension) {
            "kt", "kts" -> KEYWORDS_KOTLIN
            "java" -> KEYWORDS_JAVA
            "js", "ts", "json" -> KEYWORDS_JS // JSON treats keys as strings usually, but strictly no keywords. JS highlighting works okay for JSON values.
            "rb" -> KEYWORDS_RUBY
            else -> emptyArray()
        }

        if (keywords.isNotEmpty()) {
            val keywordPattern = Pattern.compile("\\b(" + keywords.joinToString("|") + ")\\b")
            applySpan(spannable, keywordPattern, COLOR_KEYWORD)
        }

        applySpan(spannable, PATTERN_STRING, COLOR_STRING)
        applySpan(spannable, PATTERN_NUMBER, COLOR_NUMBER)
        applySpan(spannable, PATTERN_COMMENT, COLOR_COMMENT)

        if (extension == "kt" || extension == "java") {
             applySpan(spannable, Pattern.compile("@\\w+"), COLOR_ANNOTATION)
        }

        return spannable
    }

    private fun applySpan(spannable: Spannable, pattern: Pattern, color: Int) {
        val matcher = pattern.matcher(spannable)
        while (matcher.find()) {
            spannable.setSpan(
                ForegroundColorSpan(color),
                matcher.start(),
                matcher.end(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
