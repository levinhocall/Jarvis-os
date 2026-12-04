package com.jarvis.assistant.ui.chat

/** Small, deterministic display formatter. Never parses HTML, links, or executable content. */
internal object ChatMarkdown {
    internal enum class Kind { HEADING, INLINE_CODE, FENCED_CODE }
    internal data class Span(val kind: Kind, val start: Int, val end: Int, val level: Int = 0)
    internal data class Rendered(val text: String, val spans: List<Span> = emptyList())

    private const val MAX_FORMAT_LENGTH = 64 * 1024
    private val heading = Regex("^(#{1,6})[ \t]+(?=\\S)")
    private val bullet = Regex("^( {0,3})[-+*][ \t]+(?=\\S)")
    private val openingFence = Regex("^ {0,3}(`{3,}|~{3,})[A-Za-z0-9_+.#-]*[ \t]*$")
    private val closingFence = Regex("^ {0,3}(`{3,}|~{3,})[ \t]*$")

    fun render(source: String): Rendered {
        if (source.length > MAX_FORMAT_LENGTH || source.isEmpty()) return Rendered(source)
        val output = StringBuilder(source.length)
        val spans = mutableListOf<Span>()
        var open: String? = null
        var codeStart = 0
        for (rawLine in source.split('\n')) {
            val line = rawLine.removeSuffix("\r")
            val currentFence = open
            if (currentFence != null) {
                val candidate = closingFence.matchEntire(line)?.groupValues?.get(1)
                if (candidate != null && candidate[0] == currentFence[0] && candidate.length >= currentFence.length) {
                    if (codeStart < output.length) spans += Span(Kind.FENCED_CODE, codeStart, output.length)
                    open = null
                } else {
                    output.append(line).append('\n')
                }
                continue
            }
            val newFence = openingFence.matchEntire(line)?.groupValues?.get(1)
            if (newFence != null) {
                open = newFence
                codeStart = output.length
                continue
            }
            val title = heading.find(line)
            val item = if (title == null) bullet.find(line) else null
            val start = output.length
            when {
                title != null -> appendInline(line.substring(title.range.last + 1), output, spans)
                item != null -> {
                    output.append(item.groupValues[1]).append("• ")
                    appendInline(line.substring(item.range.last + 1), output, spans)
                }
                else -> appendInline(line, output, spans)
            }
            if (title != null && output.length > start) {
                spans += Span(Kind.HEADING, start, output.length, title.groupValues[1].length)
            }
            output.append('\n')
        }
        // A response can still be streaming. Display incoming fenced content readably even before closure.
        if (open != null && codeStart < output.length) spans += Span(Kind.FENCED_CODE, codeStart, output.length)
        if (output.isNotEmpty()) output.setLength(output.length - 1)
        val end = output.length
        return Rendered(output.toString(), spans.mapNotNull { span ->
            if (span.start >= end) null else span.copy(end = minOf(span.end, end))
        })
    }

    private fun appendInline(line: String, output: StringBuilder, spans: MutableList<Span>) {
        var index = 0
        while (index < line.length) {
            val ch = line[index]
            if (ch == '\\' && line.getOrNull(index + 1) == '`') {
                output.append('`')
                index += 2
                continue
            }
            if (ch != '`') {
                output.append(ch)
                index++
                continue
            }
            val markerStart = index
            while (index < line.length && line[index] == '`') index++
            val width = index - markerStart
            var candidate = index
            var matching = -1
            while (candidate < line.length) {
                val marker = line.indexOf('`', candidate)
                if (marker == -1) break
                candidate = marker
                while (candidate < line.length && line[candidate] == '`') candidate++
                if (candidate - marker == width) {
                    matching = marker
                    break
                }
            }
            if (matching < 0) {
                output.append(line, markerStart, index)
            } else {
                val codeStart = output.length
                output.append(line, index, matching)
                if (output.length > codeStart) spans += Span(Kind.INLINE_CODE, codeStart, output.length)
                index = matching + width
            }
        }
    }
}
