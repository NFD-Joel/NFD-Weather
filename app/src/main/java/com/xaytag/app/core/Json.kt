package com.xaytag.app.core

/** Kleines JSON ohne Bibliothek, damit Speicher und Sicherung dasselbe lesbare Format haben und sich ohne Android testen lassen. */
object Json {
    fun write(v: Any?, indent: String = ""): String = when (v) {
        null -> "null"
        is String -> quote(v)
        is Number, is Boolean -> v.toString()
        is Map<*, *> -> if (v.isEmpty()) "{}" else v.entries.joinToString(",\n", "{\n", "\n$indent}") { (k, x) -> "$indent  ${quote(k.toString())}: ${write(x, "$indent  ")}" }
        is Collection<*> -> if (v.none { it is Map<*, *> }) v.joinToString(", ", "[", "]") { write(it) } else v.joinToString(",\n", "[\n", "\n$indent]") { "$indent  ${write(it, "$indent  ")}" }
        else -> quote(v.toString())
    }

    private fun quote(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\""); c == '\\' -> append("\\\\"); c == '\n' -> append("\\n")
            c < ' ' || c == '\u2028' || c == '\u2029' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }

    fun read(text: String): Any? = Reader(text.removePrefix("\uFEFF")).run { value(0).also { space(); require(at == s.length) { "Ende erwartet" } } }

    private class Reader(val s: String) {
        var at = 0
        fun space() { while (at < s.length && s[at].isWhitespace()) at++ }
        fun take(c: Char): Boolean { space(); return (at < s.length && s[at] == c).also { if (it) at++ } }
        fun need(c: Char) = require(take(c)) { "'$c' erwartet bei $at" }
        fun word(w: String) { require(s.startsWith(w, at)) { "Unbekannt bei $at" }; at += w.length }

        fun value(depth: Int): Any? {
            require(depth < 20) { "Zu tief" }
            space()
            require(at < s.length) { "Zu kurz" }
            return when (s[at]) {
                '{' -> { at++; val m = LinkedHashMap<String, Any?>(); if (!take('}')) { do { space(); val k = string(); need(':'); m[k] = value(depth + 1) } while (take(',')); need('}') }; m }
                '[' -> { at++; val l = ArrayList<Any?>(); if (!take(']')) { do l += value(depth + 1) while (take(',')); need(']') }; l }
                '"' -> string()
                't' -> { word("true"); true }
                'f' -> { word("false"); false }
                'n' -> { word("null"); null }
                else -> { val from = at; while (at < s.length && s[at] in "+-.eE0123456789") at++; s.substring(from, at).let { it.toLongOrNull() ?: it.toDouble() } }
            }
        }

        fun string(): String {
            require(at < s.length && s[at] == '"') { "Text erwartet bei $at" }
            at++
            return buildString {
                while (true) {
                    val c = s[at++]
                    if (c == '"') break
                    if (c != '\\') { append(c); continue }
                    when (val e = s[at++]) { 'n' -> append('\n'); 't' -> append('\t'); 'r' -> append('\r'); 'b' -> append('\b'); 'f' -> append('\u000c'); 'u' -> { append(s.substring(at, at + 4).toInt(16).toChar()); at += 4 }; else -> append(e) }
                }
            }
        }
    }
}
