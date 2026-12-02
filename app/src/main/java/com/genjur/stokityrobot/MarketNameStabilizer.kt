package com.genjur.stokityrobot

/**
 * Dampens frame-to-frame OCR flicker in the visible market label.
 * A newly recognized symbol (including its OTC suffix) replaces the previous
 * market immediately so switching markets is reflected without waiting for
 * multiple OCR cycles.
 *
 * A few missing OCR frames are tolerated while the floating panel moves. If the
 * label remains unreadable, expire the old value instead of showing a stale market
 * indefinitely; a newly detected market replaces it immediately.
 */
class MarketNameStabilizer(
    private val confirmations: Int = 1,
    private val otcRemovalConfirmations: Int = 1,
    private val missingFrameLimit: Int = 4
) {
    private var current: String? = null
    private var pending: String? = null
    private var pendingCount = 0
    private var missingCount = 0

    fun add(rawMarket: String?): String? {
        val detected = normalize(rawMarket)
        if (detected == null) {
            missingCount++
            if (missingCount > missingFrameLimit) {
                current = null
                pending = null
                pendingCount = 0
            }
            return current
        }
        missingCount = 0
        val existing = current
        if (existing == detected) {
            pending = null
            pendingCount = 0
            return current
        }
        if (existing != null && base(existing) == base(detected) &&
            existing.endsWith(" OTC") && !detected.endsWith(" OTC")) {
            if (pending == detected) pendingCount++ else {
                pending = detected
                pendingCount = 1
            }
            if (pendingCount >= otcRemovalConfirmations) {
                current = detected
                pending = null
                pendingCount = 0
            }
            return current
        }
        if (pending == detected) pendingCount++ else {
            pending = detected
            pendingCount = 1
        }
        if (pendingCount >= confirmations) {
            current = detected
            pending = null
            pendingCount = 0
        }
        return current
    }

    private fun normalize(value: String?): String? {
        val text = value?.trim()?.uppercase()?.replace(Regex("\\s+"), " ") ?: return null
        if (text.isBlank()) return null
        val otc = Regex("\\s*\\(?OTC\\)?$", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val symbol = text.replace(Regex("\\s*\\(?OTC\\)?$", RegexOption.IGNORE_CASE), "").trim()
        if (symbol.isBlank()) return null
        return symbol + if (otc) " OTC" else ""
    }

    private fun base(value: String): String = value.removeSuffix(" OTC").trim()
}