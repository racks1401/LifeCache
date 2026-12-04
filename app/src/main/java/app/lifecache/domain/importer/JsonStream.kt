package app.lifecache.domain.importer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.Reader

class MalformedJsonException(message: String) : Exception(message)

// Pull reader that builds only the subtrees asked for, so large exports stream.
class JsonStream(private val reader: Reader) {
    private val buf = CharArray(BUFFER)
    private var len = 0
    private var pos = 0

    fun peekChar(): Char? {
        skipWhitespace()
        return current()
    }

    fun expect(c: Char) {
        skipWhitespace()
        val got = current() ?: throw MalformedJsonException("expected $c, got end of input")
        if (got != c) throw MalformedJsonException("expected $c, got $got")
        pos++
    }

    // Inside an object or array: consumes a separating comma and reports whether another item follows.
    fun hasNext(close: Char): Boolean {
        skipWhitespace()
        when (current()) {
            ',' -> { pos++; return true }
            close -> { pos++; return false }
            null -> throw MalformedJsonException("unexpected end of input")
            else -> return true
        }
    }

    fun beginObjectBody(): Boolean { expect('{'); return !consumeIf('}') }
    fun beginArrayBody(): Boolean { expect('['); return !consumeIf(']') }

    fun readName(): String {
        val name = readString()
        expect(':')
        return name
    }

    fun readValue(): JsonElement = value(build = true)!!
    fun skipValue() { value(build = false) }

    private fun value(build: Boolean): JsonElement? {
        skipWhitespace()
        return when (val c = current() ?: throw MalformedJsonException("unexpected end of input")) {
            '{' -> {
                val map = if (build) LinkedHashMap<String, JsonElement>() else null
                if (beginObjectBody()) {
                    do {
                        val name = readName()
                        val v = value(build)
                        if (map != null) map[name] = v!!
                    } while (hasNext('}'))
                }
                map?.let(::JsonObject)
            }
            '[' -> {
                val list = if (build) ArrayList<JsonElement>() else null
                if (beginArrayBody()) {
                    do { value(build)?.let { list?.add(it) } } while (hasNext(']'))
                }
                list?.let(::JsonArray)
            }
            '"' -> readString().let { if (build) JsonPrimitive(it) else null }
            't', 'f', 'n' -> {
                val word = readWord()
                if (!build) return null
                when (word) {
                    "true" -> JsonPrimitive(true)
                    "false" -> JsonPrimitive(false)
                    "null" -> JsonNull
                    else -> throw MalformedJsonException("bad literal $word")
                }
            }
            else -> {
                if (c != '-' && !c.isDigit()) throw MalformedJsonException("unexpected $c")
                val word = readWord()
                if (build) word.toLongOrNull()?.let(::JsonPrimitive) ?: word.toDoubleOrNull()?.let(::JsonPrimitive)
                    ?: throw MalformedJsonException("bad number $word") else null
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (true) {
            val c = next() ?: throw MalformedJsonException("unterminated string")
            when (c) {
                '"' -> return sb.toString()
                '\\' -> when (val e = next()) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'u' -> sb.append(((1..4).map { next() ?: '0' }.joinToString("")).toInt(HEX).toChar())
                    null -> throw MalformedJsonException("unterminated escape")
                    else -> sb.append(e)
                }
                else -> sb.append(c)
            }
        }
    }

    private fun readWord(): String {
        val sb = StringBuilder()
        while (true) {
            val c = current() ?: break
            if (c.isLetterOrDigit() || c == '-' || c == '+' || c == '.') { sb.append(c); pos++ } else break
        }
        return sb.toString()
    }

    private fun consumeIf(c: Char): Boolean {
        skipWhitespace()
        return if (current() == c) { pos++; true } else false
    }

    private fun skipWhitespace() {
        while (true) {
            val c = current() ?: return
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\uFEFF') pos++ else return
        }
    }

    private fun next(): Char? = current()?.also { pos++ }

    private fun current(): Char? {
        if (pos >= len) {
            len = reader.read(buf)
            pos = 0
            if (len <= 0) { len = 0; return null }
        }
        return buf[pos]
    }

    companion object {
        private const val BUFFER = 16 * 1024
        private const val HEX = 16
    }
}
