package app.lifecache.domain.importer

import app.lifecache.domain.model.Provenance
import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SignalKind
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.model.TimeCandidate
import app.lifecache.domain.model.TimestampSource
import app.lifecache.domain.util.ContentHash
import app.lifecache.domain.util.Meta
import java.io.BufferedReader
import java.io.Reader
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId

data class Attachment(val fileName: String?)

// WhatsApp "Export chat" text, Android and iOS line formats, dates read as dd/mm.
class ChatExportParser(private val zone: ZoneId, private val storeSnippets: Boolean) {

    private data class Pending(val ms: Long, val sender: String, val text: StringBuilder, val systemMark: Boolean)

    fun parse(reader: Reader, thread: String, onSignal: (RawSignal) -> Unit): ParseStats {
        var pending: Pending? = null
        var recognized = 0
        var emitted = 0
        val seen = mutableMapOf<String, Int>()
        fun flush() {
            val p = pending ?: return
            pending = null
            toSignal(p, thread, seen)?.let { emitted++; onSignal(it) }
        }
        BufferedReader(reader).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.replace(LTR, "").trimEnd()
                val header = parseHeader(line)
                if (header == null) {
                    pending?.text?.append('\n')?.append(line)
                    return@forEach
                }
                recognized++
                flush()
                val (ms, rest, mark) = header
                val split = rest.indexOf(": ")
                if (split > 0) pending = Pending(ms, rest.substring(0, split), StringBuilder(rest.substring(split + 2)), mark)
            }
        }
        flush()
        if (recognized == 0) throw UnknownFormatException()
        return ParseStats(recognized, emitted)
    }

    private fun toSignal(p: Pending, thread: String, seen: MutableMap<String, Int>): RawSignal? {
        val body = p.text.toString().trim()
        val attachment = attachment(body)
        if (p.systemMark && attachment == null) return null
        val sender = shortSender(p.sender)
        val base = ContentHash.ofText("$thread|${p.ms}|$sender|$body").take(ID_HASH_LEN)
        val n = seen.merge(base, 1, Int::plus)!!
        val snippet = if (storeSnippets) body.replace('\n', ' ').take(MAX_SNIPPET) else null
        return RawSignal(
            sourceType = SourceType.MESSAGE, externalId = "imp:chat:$base:$n", kind = SignalKind.OBSERVED,
            startMs = p.ms, zoneId = zone.id, timeSource = TimestampSource.SYSTEM_EVENT,
            timeCandidates = listOf(TimeCandidate(p.ms, TimestampSource.SYSTEM_EVENT, "export")),
            title = thread, text = snippet,
            metaJson = Meta.of(
                "thread" to thread, "sender" to sender,
                "attachment" to attachment?.fileName, "media" to (attachment != null),
            ),
            provenance = Provenance.IMPORTED,
        )
    }

    private fun parseHeader(line: String): Triple<Long, String, Boolean>? {
        val m = android.matchEntire(line) ?: ios.matchEntire(line) ?: return null
        val g = m.groupValues
        val ms = toMs(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toIntOrNull() ?: 0, g[7]) ?: return null
        val rest = g[8]
        return Triple(ms, rest, rest.contains(LTR_CHAR))
    }

    private fun toMs(a: Int, b: Int, y: Int, h: Int, min: Int, s: Int, ampm: String): Long? {
        val year = if (y < CENTURY) y + 2000 else y
        val (day, month) = if (b > MONTHS && a <= MONTHS) b to a else a to b
        val marker = ampm.lowercase().filter { it == 'a' || it == 'p' }
        val hour = when {
            marker == "p" && h < NOON -> h + NOON
            marker == "a" && h == NOON -> 0
            else -> h
        }
        return try {
            LocalDateTime.of(year, month, day, hour, min, s).atZone(zone).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    companion object {
        private const val MAX_SNIPPET = 80
        private const val MAX_SENDER = 16
        private const val ID_HASH_LEN = 20
        private const val CENTURY = 100
        private const val MONTHS = 12
        private const val NOON = 12
        private const val LTR_CHAR = '\u200E'
        private val LTR = Regex("^[\u200E\u200F\uFEFF]+")
        private const val DATE = """(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2,4}),?\s+(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?"""
        private const val AMPM = """(?:[\s\u202F\u00A0]*([AaPp]\.?\s?[Mm]\.?))?"""
        private val android = Regex("""^$DATE$AMPM\s+[-\u2013]\s+(.*)$""")
        private val ios = Regex("""^\[$DATE$AMPM]\s+(.*)$""")
        private val attachedTag = Regex("""<attached:\s*([^>]+)>""", RegexOption.IGNORE_CASE)
        private val fileAttached = Regex("""^(.+?)\s*\(file attached\)""", RegexOption.IGNORE_CASE)
        private val omitted = Regex("""^(<Media omitted>|(image|video|audio|document|sticker|GIF) omitted)$""", RegexOption.IGNORE_CASE)
        private val phone = Regex("""^[+\d][\d\s()\-]{5,}$""")

        fun attachment(body: String): Attachment? {
            val text = body.replace(LTR, "").trim()
            attachedTag.find(text)?.let { return Attachment(it.groupValues[1].trim()) }
            fileAttached.find(text)?.let { return Attachment(it.groupValues[1].substringBefore(" \u2022 ").trim()) }
            if (omitted.matches(text)) return Attachment(null)
            return null
        }

        fun shortSender(name: String): String {
            val n = name.replace(LTR, "").trim()
            if (phone.matches(n)) return "Contact"
            return n.split(' ').first().take(MAX_SENDER)
        }

        fun threadFromFileName(fileName: String): String {
            val base = fileName.substringBeforeLast('.').trim()
            val m = Regex("""^WhatsApp Chat (?:with|-)\s*(.+)$""", RegexOption.IGNORE_CASE).find(base)
            return (m?.groupValues?.get(1) ?: base).trim().ifEmpty { base }
        }
    }
}
