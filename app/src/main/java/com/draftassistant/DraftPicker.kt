package com.draftassistant

/**
 * Ranks OCR-read draft cards according to the user's two preferred picks.
 * Upgrade/doubling cards for MAIN come first, then MAIN unit cards,
 * then the same two categories for LEFT.
 */
object DraftPicker {
    fun recommend(cardTexts: List<String>, mainPick: String, leftPick: String): String? {
        val options = cardTexts.mapNotNull { parseOption(it) }.distinctBy { it.text.lowercase() }
        if (options.isEmpty()) return null

        fun matching(unit: String) = options.filter { it.unit.equals(unit, ignoreCase = true) }
        fun upgradeFirst(unit: String): String? =
            matching(unit).firstOrNull { it.isUpgrade }?.text
                ?: matching(unit).firstOrNull()?.text

        if (mainPick.isNotBlank()) {
            matching(mainPick).firstOrNull { it.isUpgrade }?.let { return it.text }
            matching(mainPick).firstOrNull()?.let { return it.text }
        }
        if (leftPick.isNotBlank()) {
            matching(leftPick).firstOrNull { it.isUpgrade }?.let { return it.text }
            matching(leftPick).firstOrNull()?.let { return it.text }
        }
        return null
    }

    private data class Option(val text: String, val unit: String, val isUpgrade: Boolean)

    private fun parseOption(raw: String): Option? {
        val text = raw.replace(Regex("\\s+"), " ").trim()
        if (text.isBlank()) return null
        val unit = UnitRoster.all.sortedByDescending { it.length }
            .firstOrNull { name ->
                Regex("(?i)(?<![A-Za-z])" + Regex.escape(name) + "(?![A-Za-z])")
                    .containsMatchIn(text)
            } ?: return null

        // x2/2x and explicit upgrade wording are upgrades. A plain +N card
        // remains a unit-add card and is ranked after upgrade cards.
        val upgrade = Regex(
            "(?i)(\\bx\\s*2\\b|\\b2\\s*x\\b|\\bupgrade\\b|\\blevel\\b|\\bevolve\\b|\\bboost\\b|\\bincrease\\b|\\bbuff\\b)"
        ).containsMatchIn(text)
        return Option(text, unit, upgrade)
    }
}
