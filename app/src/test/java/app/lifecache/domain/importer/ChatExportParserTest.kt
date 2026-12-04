package app.lifecache.domain.importer

import app.lifecache.domain.model.RawSignal
import app.lifecache.domain.model.SourceType
import app.lifecache.domain.util.Meta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ChatExportParserTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun parse(name: String, snippets: Boolean = true): List<RawSignal> {
        val out = mutableListOf<RawSignal>()
        val thread = ChatExportParser.threadFromFileName(name)
        javaClass.getResourceAsStream("/import/$name")!!.reader().use {
            ChatExportParser(zone, snippets).parse(it, thread) { s -> out += s }
        }
        return out
    }

    private fun local(s: RawSignal) = LocalDateTime.ofInstant(Instant.ofEpochMilli(s.startMs), zone)
    private fun meta(s: RawSignal) = Meta.read(s.metaJson)

    @Test fun android24hFormat() {
        val msgs = parse("WhatsApp Chat with Project Group.txt")
        assertEquals(5, msgs.size)
        assertTrue(msgs.all { it.title == "Project Group" && it.sourceType == SourceType.MESSAGE })
        val shared = msgs[1]
        assertEquals(LocalDateTime.of(2026, 11, 26, 10, 45), local(shared))
        assertEquals("Presentation_final.pdf", meta(shared)["attachment"])
        assertEquals("Ravi", meta(shared)["sender"])
        assertEquals("Asha", meta(msgs[0])["sender"])
        val multi = msgs[2]
        assertEquals("Thanks, looks good. Second line of the same message and a third.", multi.text)
        assertEquals("Contact", meta(msgs[3])["sender"])
        assertEquals("true", meta(msgs[3])["media"])
        assertNull(meta(msgs[3])["attachment"])
        assertEquals(LocalDateTime.of(2026, 4, 3, 9, 0), local(msgs[4]))
    }

    @Test fun android12hFormat() {
        val msgs = parse("WhatsApp Chat with Hostel friends.txt")
        assertEquals(listOf(9 to 5, 12 to 30, 0 to 5, 19 to 15), msgs.map { local(it).hour to local(it).minute })
        assertEquals("Hostel friends", msgs.first().title)
    }

    @Test fun iosFormat() {
        val msgs = parse("WhatsApp Chat - Family.txt")
        assertEquals(4, msgs.size)
        assertEquals(LocalDateTime.of(2026, 11, 26, 10, 45, 12), local(msgs[0]))
        assertEquals("00000012-Notes.pdf", meta(msgs[1])["attachment"])
        assertEquals("Call me when free", msgs[2].text)
        assertEquals(LocalDateTime.of(2026, 11, 26, 14, 5), local(msgs[2]))
        assertEquals("true", meta(msgs[3])["media"])
        assertEquals("Family", msgs[0].title)
    }

    @Test fun snippetsOffStoresNoText() {
        val msgs = parse("WhatsApp Chat with Project Group.txt", snippets = false)
        assertTrue(msgs.all { it.text == null })
        assertEquals("Presentation_final.pdf", meta(msgs[1])["attachment"])
    }

    @Test fun snippetIsCapped() {
        val long = "x".repeat(200)
        val out = mutableListOf<RawSignal>()
        ChatExportParser(zone, true).parse(StringReader("26/11/2026, 10:45 - A: $long"), "T") { out += it }
        assertEquals(80, out.single().text!!.length)
    }

    @Test fun reimportGivesSameIds() {
        assertEquals(parse("WhatsApp Chat - Family.txt").map { it.externalId }, parse("WhatsApp Chat - Family.txt").map { it.externalId })
    }

    @Test(expected = UnknownFormatException::class)
    fun notAChat() {
        ChatExportParser(zone, false).parse(StringReader("{\"a\": 1}\nhello"), "T") {}
    }
}
