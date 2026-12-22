package com.todomd

object Tags {
    private val TAG_REGEX = Regex("""(?:^|\s)#([A-Za-zА-Яа-яЁё][A-Za-zА-Яа-яЁё0-9_-]*)""")

    fun extract(title: String, note: String = ""): List<String> {
        val hasInTitle = title.indexOf('#') != -1
        val hasInNote = note.indexOf('#') != -1
        if (!hasInTitle && !hasInNote) return emptyList()
        val seen = LinkedHashSet<String>()
        if (hasInTitle) {
            for (m in TAG_REGEX.findAll(title)) {
                val tag = m.groupValues[1].lowercase()
                if (tag.isNotEmpty()) seen.add(tag)
            }
        }
        if (hasInNote) {
            for (m in TAG_REGEX.findAll(note)) {
                val tag = m.groupValues[1].lowercase()
                if (tag.isNotEmpty()) seen.add(tag)
            }
        }
        return if (seen.isEmpty()) emptyList() else seen.toList()
    }

    fun parseRaw(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var start = 0
        val len = raw.length
        while (start < len) {
            var comma = raw.indexOf(',', start)
            if (comma == -1) comma = len
            var s = start
            var e = comma
            while (s < e && raw[s] <= ' ') s++
            while (e > s && raw[e - 1] <= ' ') e--
            if (e > s) out.add(raw.substring(s, e))
            start = comma + 1
        }
        return out
    }
}
