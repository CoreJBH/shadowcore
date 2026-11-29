package com.corejbh.shadowcore.wallet

import com.corejbh.shadowcore.common.MoneroAddress

/**
 * A `monero:` payment URI, the thing a QR code carries.
 *
 * `monero:<address>?tx_amount=1.25&tx_payment_id=<hex>&recipient_name=<name>`
 * A bare address is accepted too, because that is what a copy button usually
 * leaves on the clipboard. Parsing is structural: the address must pass the
 * 95/106-character check, and an amount that does not parse is dropped rather
 * than guessed.
 */
object MoneroUri {
    data class Parts(
        val address: String,
        val amountAtomic: Long? = null,
        val paymentId: String? = null,
        val recipientName: String = "",
    )

    fun parse(text: String): Parts? {
        val trimmed = text.trim().replace("\n", "").replace(" ", "")
        if (trimmed.isEmpty()) return null
        val withoutScheme = when {
            trimmed.startsWith("monero://", ignoreCase = true) -> trimmed.substring(9)
            trimmed.startsWith("monero:", ignoreCase = true) -> trimmed.substring(7)
            else -> trimmed
        }
        val address = withoutScheme.substringBefore('?').trimEnd('/')
        if (!MoneroAddress.isPlausible(address)) return null
        if ('?' !in withoutScheme) return Parts(address)
        val query = withoutScheme.substringAfter('?')
        val params = query.split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=', "").lowercase()
            val value = pair.substringAfter('=', "")
            if (key.isBlank()) null else key to value
        }.toMap()
        return Parts(
            address = address,
            amountAtomic = params["tx_amount"]?.let { XmrAmount.parse(it) },
            paymentId = params["tx_payment_id"]?.takeIf { it.length == 64 },
            recipientName = params["recipient_name"].orEmpty(),
        )
    }
}
