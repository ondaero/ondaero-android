// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/** The final Markdown lines are shared with the desktop and web clients. */
internal data class NoteParts(val text: String, val refs: List<String>) {
    val boards get() = refs.mapNotNull { board.matchEntire(it)?.groupValues?.get(1) }
    fun pinned(id: String) = pin(id) in refs
    fun toggle(line: String) = copy(refs = if (line in refs) refs - line else refs + line)
    fun encode(): String = (listOf(text).filter { it.isNotEmpty() } + refs).joinToString("\n")
    fun fits(): Boolean = encode().let { it.codePointCount(0, it.length) <= 60_000 }

    companion object {
        private val board = Regex("↗ \\[Ondaero]\\(ondaero://board/([A-Za-z0-9_-]+)\\)")
        private val file = Regex("📌 \\[Ondaero]\\(ondaero://file/([A-Za-z0-9_-]+)\\)")
        fun project(id: String) = "↗ [Ondaero](ondaero://board/$id)"
        fun pin(id: String) = "📌 [Ondaero](ondaero://file/$id)"
        fun parse(raw: String): NoteParts {
            var end = raw.length
            val refs = mutableListOf<String>()
            while (end > 0) {
                val start = raw.lastIndexOf('\n', end - 1) + 1
                val line = raw.substring(start, end)
                if (!board.matches(line) && !file.matches(line)) break
                refs.add(line)
                end = (start - 1).coerceAtLeast(0)
            }
            return NoteParts(raw.substring(0, end), refs.reversed())
        }

        fun rebase(base: String, mine: String, remote: String): String {
            if (mine == base) return remote
            if (remote == base || remote == mine) return mine
            val old = parse(base)
            val local = parse(mine)
            val latest = parse(remote)
            val keep = latest.refs - (old.refs - local.refs).toSet()
            return NoteParts(if (local.text == old.text) latest.text else local.text,
                (keep + (local.refs - old.refs.toSet())).distinct()).encode()
        }
    }
}
