// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

/** Only the display label is split. The hub keeps one name, including its icon. */
internal data class ListLabel(val emoji: String?, val title: String) {
    fun toggle(symbol: String) = if (symbol == emoji) title else "$symbol $title"

    companion object {
        val symbols = listOf("🚀", "📌", "🎨", "💻", "📦", "💡", "🔥", "✅")
        private const val base = "[☀-➿🀀-🫿⌚⌛⏰⭐⭕][\uFE0F🏻-🏿]*"
        private val symbol = Regex("$base(?:\u200D$base)*")

        fun parse(name: String): ListLabel {
            val first = name.takeWhile { !it.isWhitespace() }
            return if (symbol.matches(first)) ListLabel(first, name.drop(first.length).trimStart())
            else ListLabel(null, name)
        }
    }
}
