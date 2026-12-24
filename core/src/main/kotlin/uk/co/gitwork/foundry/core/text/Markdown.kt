package uk.co.gitwork.foundry.core.text

/**
 * Markdown split into blocks, for wiki pages and Dispatch's answers. Line-based and forgiving:
 * anything it doesn't know is a paragraph, never dropped, so half an answer still reads.
 */
object Markdown {
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class Items(val items: List<Item>) : Block
        data class Code(val text: String) : Block
        data class Quote(val text: String) : Block
        data object Rule : Block
        data class Table(val header: List<String>, val rows: List<List<String>>) : Block
    }

    /** [number] for a numbered item; [checked] for a task-list one. */
    data class Item(val depth: Int, val number: Int?, val checked: Boolean?, val text: String)

    sealed interface Part {
        data class Plain(val block: Block) : Part
        data class Question(val text: String, val answer: List<Block>) : Part
    }

    /** An H2 or H3 ending in "?" gathers what follows, to the next heading of its level or higher (web §184). */
    fun fold(blocks: List<Block>): List<Part> {
        val parts = mutableListOf<Part>()
        var question: Block.Heading? = null
        var answer = mutableListOf<Block>()
        fun close() {
            question?.let { parts += Part.Question(it.text, answer) }
            question = null
            answer = mutableListOf()
        }
        for (block in blocks) {
            if (block is Block.Heading) {
                if (question?.let { block.level <= it.level } == true) close()
                if (block.level in 2..3 && block.text.trim().endsWith("?")) {
                    close()
                    question = block
                    continue
                }
            }
            if (question != null) answer += block else parts += Part.Plain(block)
        }
        close()
        return parts
    }

    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = mutableListOf<String>()
        val items = mutableListOf<Item>()
        val quote = mutableListOf<String>()
        var code: MutableList<String>? = null
        val lines = markdown.replace("\r\n", "\n").split("\n")

        fun flush() {
            if (paragraph.isNotEmpty()) blocks += Block.Paragraph(paragraph.joinToString("\n"))
            if (items.isNotEmpty()) blocks += Block.Items(items.toList())
            if (quote.isNotEmpty()) blocks += Block.Quote(quote.joinToString("\n"))
            paragraph.clear(); items.clear(); quote.clear()
        }

        var index = 0
        while (index < lines.size) {
            val raw = lines[index]
            val line = raw.trim()
            index += 1

            if (line.startsWith("```") || line.startsWith("~~~")) {
                val open = code
                if (open != null) { blocks += Block.Code(open.joinToString("\n")); code = null } else { flush(); code = mutableListOf() }
                continue
            }
            code?.let { it += raw } ?: when {
                line.isEmpty() -> flush()
                heading.matches(line) -> {
                    flush()
                    val hashes = line.takeWhile { it == '#' }.length
                    blocks += Block.Heading(hashes, line.drop(hashes).trim().trim('#').trim())
                }
                isRule(line) -> { flush(); blocks += Block.Rule }
                line.startsWith(">") -> {
                    if (quote.isEmpty()) flush()
                    quote += line.drop(1).trim()
                }
                line.startsWith("|") && index < lines.size && isTableSeparator(lines[index]) -> {
                    flush()
                    val header = cells(line)
                    index += 1
                    val rows = mutableListOf<List<String>>()
                    while (index < lines.size && lines[index].trim().startsWith("|")) {
                        val row = cells(lines[index])
                        rows += List(header.size) { row.getOrElse(it) { "" } }
                        index += 1
                    }
                    blocks += Block.Table(header, rows)
                }
                else -> {
                    val item = item(raw)
                    when {
                        item != null -> { if (items.isEmpty()) flush(); items += item }
                        // Indented with no marker: it carries on the item above.
                        items.isNotEmpty() && raw.startsWith("  ") ->
                            items[items.lastIndex] = items.last().let { it.copy(text = it.text + " " + line) }
                        else -> { if (paragraph.isEmpty()) flush(); paragraph += line }
                    }
                }
            }
        }
        code?.let { blocks += Block.Code(it.joinToString("\n")) }
        flush()
        return blocks
    }

    private val heading = Regex("#{1,6} .*")
    private val marker = Regex("""(?:[-*+]|(\d+)[.)]) (.*)""")

    private fun isRule(line: String): Boolean {
        val marks = line.replace(" ", "")
        return marks.length >= 3 && marks[0] in "-*_" && marks.all { it == marks[0] }
    }

    private fun item(raw: String): Item? {
        val indent = raw.takeWhile { it == ' ' || it == '\t' }.fold(0) { sum, it -> sum + if (it == '\t') 4 else 1 }
        val match = marker.matchEntire(raw.trim()) ?: return null
        var text = match.groupValues[2]
        val checked = when {
            text.startsWith("[ ] ") -> false
            text.startsWith("[x] ", ignoreCase = true) -> true
            else -> null
        }
        if (checked != null) text = text.drop(4)
        return Item(minOf(indent / 2, 4), match.groupValues[1].toIntOrNull(), checked, text)
    }

    private fun isTableSeparator(raw: String): Boolean {
        val line = raw.trim()
        return line.isNotEmpty() && line[0] in "|:-" && '-' in line && line.all { it in "|-: " }
    }

    private fun cells(raw: String) = raw.trim().removePrefix("|").removeSuffix("|").split("|").map(String::trim)
}

/** A run of text and how it's styled: what `**bold**`, `_italic_`, `` `code` `` and `[link](url)` become. */
data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
)

/** Inline Markdown. Marks inside a word (snake_case) are left as they are. */
fun Markdown.inline(text: String): List<Span> = InlineParser(text).parse()

/** The text without its marks, for search and one-line previews. */
fun Markdown.plain(markdown: String): String = markdown.lines()
    .joinToString("\n") { line -> inline(line.trim().trimStart('#', '>', ' ')).joinToString("") { it.text } }
    .trim()

private val listMark = Regex("""^\s*(?:>\s*)*(?:[-*+]|\d+[.)])\s+(?:\[[ xX]]\s+)?""")

/** The words on one line, for a card's preview: no list, task or quote marks, no rules or fences. */
fun Markdown.preview(markdown: String): String = markdown.lines()
    .filterNot { line -> line.trim().let { it.startsWith("```") || it.startsWith("~~~") || (it.length >= 3 && it.all { c -> c in "-*_ |:" }) } }
    .joinToString("\n") { it.replaceFirst(listMark, "") }
    .let(::plain).lines().map(String::trim).filter(String::isNotEmpty).joinToString(" ")

private class InlineParser(private val source: String) {
    private val out = mutableListOf<Span>()
    private val plain = StringBuilder()

    fun parse(): List<Span> { parse(source, Span("")); return out }

    private fun flush(style: Span) {
        if (plain.isNotEmpty()) out += style.copy(text = plain.toString())
        plain.clear()
    }

    private fun parse(text: String, style: Span) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val rest = text.substring(i)
            if (c == '\\' && i + 1 < text.length && text[i + 1] in "\\`*_{}[]()#+-.!|~>") { plain.append(text[i + 1]); i += 2; continue }
            if (c == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i) { flush(style); out += style.copy(text = text.substring(i + 1, end), code = true); i = end + 1; continue }
            }
            if (c == '[' || (c == '!' && rest.startsWith("!["))) {
                val match = link.matchAt(text, i)
                if (match != null) {
                    flush(style)
                    val label = match.groupValues[1].ifEmpty { match.groupValues[2] }
                    parse(label, style.copy(link = match.groupValues[2]))
                    flush(style.copy(link = match.groupValues[2]))
                    i = match.range.last + 1
                    continue
                }
            }
            if (style.link == null && (rest.startsWith("https://") || rest.startsWith("http://"))) {
                val url = rest.takeWhile { !it.isWhitespace() && it !in "<>\"" }.trimEnd('.', ',', ')', ';', ':', '!', '?', '*', '_')
                flush(style); out += style.copy(text = url, link = url); i += url.length; continue
            }
            val mark = marks.firstOrNull { rest.startsWith(it) }
            if (mark != null && opens(text, i, mark)) {
                val end = close(text, i + mark.length, mark)
                if (end > 0) {
                    flush(style)
                    val inner = when (mark) {
                        "**", "__" -> style.copy(bold = true)
                        "~~" -> style.copy(strike = true)
                        else -> style.copy(italic = true)
                    }
                    parse(text.substring(i + mark.length, end), inner)
                    flush(inner)
                    i = end + mark.length
                    continue
                }
            }
            plain.append(c)
            i += 1
        }
        if (style == Span("")) flush(style)
    }

    private fun opens(text: String, at: Int, mark: String): Boolean {
        val before = text.getOrNull(at - 1)
        val after = text.getOrNull(at + mark.length) ?: return false
        return !after.isWhitespace() && (mark[0] == '*' || mark == "~~" || before?.isLetterOrDigit() != true)
    }

    private fun close(text: String, from: Int, mark: String): Int {
        var at = text.indexOf(mark, from)
        while (at >= 0) {
            val doubled = mark.length == 1 && (text.getOrNull(at + 1) == mark[0] || text.getOrNull(at - 1) == mark[0])
            val inWord = mark[0] == '_' && text.getOrNull(at + mark.length)?.isLetterOrDigit() == true
            if (at > from && !text[at - 1].isWhitespace() && !doubled && !inWord) return at
            at = text.indexOf(mark, at + if (doubled) 2 else 1)
        }
        return -1
    }

    private companion object {
        val marks = listOf("**", "__", "~~", "*", "_")
        val link = Regex("""!?\[([^\]]*)]\((\S+?)(?:\s+"[^"]*")?\)""")
    }
}
