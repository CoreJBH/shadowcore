package com.corejbh.shadowcore.telemetry

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A bounded, in-memory log. There is no destination outside the device: the
 * buffer exists so DIAGNOSTICS can show what the last RPC call or engine start
 * did, and the export button writes a plain text file the user chooses to share.
 *
 * Wallet addresses, txids and pool tokens are elided before they enter the
 * buffer, so a screenshot of the log is not a copy of a private key's context.
 */
class LocalLog(private val capacity: Int = 5_000) {

    private val buffer = ArrayDeque<String>(capacity)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    @Synchronized
    fun info(tag: String, message: String) {
        append("I", tag, message)
    }

    @Synchronized
    fun warn(tag: String, message: String) {
        append("W", tag, message)
    }

    @Synchronized
    fun error(tag: String, message: String) {
        append("E", tag, message)
    }

    @Synchronized
    fun export(): String = _lines.value.joinToString("\n")

    private fun append(level: String, tag: String, message: String) {
        val stamp = TIME.format(Date())
        val line = "$stamp $level/$tag ${elide(message)}"
        buffer.addLast(line)
        while (buffer.size > capacity) buffer.removeFirst()
        _lines.value = buffer.toList()
    }

    private fun elide(message: String): String =
        message.replace(LONG_TOKEN) { match -> match.value.take(6) + "\u2026" + match.value.takeLast(4) }

    private companion object {
        val TIME = SimpleDateFormat("HH:mm:ss", Locale.US)
        // 64 hex chars (txid/hash) or 90+ base58 characters (address).
        val LONG_TOKEN = Regex("\\b[0-9a-fA-F]{64}\\b|[1-9A-HJ-NP-Za-km-z]{90,110}")
    }
}
