package com.newapi.ops.ui.home

sealed interface NoticeBlock {
    data class Heading(val text: String, val level: Int) : NoticeBlock
    data class Paragraph(val segments: List<NoticeSegment>) : NoticeBlock
    data class Bullet(val segments: List<NoticeSegment>) : NoticeBlock
    data class Code(val code: String) : NoticeBlock
}

data class NoticeSegment(
    val text: String,
    val bold: Boolean = false,
    val mono: Boolean = false,
)

/** 站点公告（轻量 HTML + Markdown）解析器，纯函数。 */
object NoticeParser {

    private val HEADING_REGEX = Regex("^(#{1,4})\\s+(.+)$")
    private val BULLET_REGEX = Regex("^(?:[-*+]|\\d+\\.)\\s+(.+)$")
    private val LINK_REGEX = Regex("\\[([^\\]]*)]\\(([^)]+)\\)")
    private val INLINE_TOKEN_REGEX = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`")
    private val BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val CLOSING_BLOCK_REGEX = Regex("</(p|div|li|h[1-6])>", RegexOption.IGNORE_CASE)
    private val LI_OPEN_REGEX = Regex("<li[^>]*>", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    fun parse(raw: String): List<NoticeBlock> {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace(BR_REGEX, "\n")
            .replace(CLOSING_BLOCK_REGEX, "\n")
            .replace(LI_OPEN_REGEX, "- ")
            .replace(HTML_TAG_REGEX, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .trim()
        if (normalized.isEmpty()) return emptyList()

        val blocks = ArrayList<NoticeBlock>()
        val lines = normalized.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed == "---" || trimmed == "***") {
                i++
                continue
            }
            if (trimmed.startsWith("```")) {
                val codeLines = ArrayList<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                if (codeLines.isNotEmpty()) {
                    blocks.add(NoticeBlock.Code(codeLines.joinToString("\n")))
                }
                continue
            }
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val text = headingMatch.groupValues[2].trim()
                if (text.isNotEmpty()) {
                    blocks.add(NoticeBlock.Heading(stripMarkdownLinks(text), level))
                }
                i++
                continue
            }
            val bulletMatch = BULLET_REGEX.matchEntire(trimmed)
            if (bulletMatch != null) {
                blocks.add(NoticeBlock.Bullet(parseInlineSegments(bulletMatch.groupValues[1].trim())))
                i++
                continue
            }
            blocks.add(NoticeBlock.Paragraph(parseInlineSegments(trimmed)))
            i++
        }
        return blocks
    }

    private fun stripMarkdownLinks(text: String): String =
        LINK_REGEX.replace(text) { m -> m.groupValues[1].ifBlank { m.groupValues[2] } }

    private fun parseInlineSegments(line: String): List<NoticeSegment> {
        val cleaned = stripMarkdownLinks(line)
        val segments = ArrayList<NoticeSegment>()
        var cursor = 0
        for (match in INLINE_TOKEN_REGEX.findAll(cleaned)) {
            if (match.range.first > cursor) {
                segments.add(NoticeSegment(cleaned.substring(cursor, match.range.first)))
            }
            val boldText = match.groups[1]?.value ?: match.groups[2]?.value
            val codeText = match.groups[3]?.value
            when {
                boldText != null -> segments.add(NoticeSegment(boldText, bold = true))
                codeText != null -> segments.add(NoticeSegment(codeText, mono = true))
            }
            cursor = match.range.last + 1
        }
        if (cursor < cleaned.length) {
            segments.add(NoticeSegment(cleaned.substring(cursor)))
        }
        return if (segments.isEmpty()) listOf(NoticeSegment(cleaned)) else segments
    }
}
