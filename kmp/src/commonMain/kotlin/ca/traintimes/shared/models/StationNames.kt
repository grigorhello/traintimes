package ca.traintimes.shared.models

/** Station names as the picker searches and the cards shorten them (the iPhone's `StationNames`, `Shared/`). */
object StationNames {
    /**
     * Whether a word of `name` starts with `prefix`, ignoring case and accents: "union" and "sta" find Union Station GO,
     * "credit" finds Port Credit GO. Words split at spaces and hyphens.
     */
    fun matches(name: String, prefix: String): Boolean {
        val wanted = fold(prefix)
        if (wanted.isEmpty()) return true
        val folded = fold(name)
        var start = 0
        while (start < folded.length) {
            if (folded.startsWith(wanted, start)) return true
            val separator = folded.indexOfFirst(start) { it == ' ' || it == '-' }
            if (separator < 0) return false
            start = separator + 1
        }
        return false
    }

    /** "Oakville GO" is "Oakville", "Union Station GO" is "Union". */
    fun short(name: String): String {
        var short = name
        for (suffix in listOf(" GO", " Station")) {
            if (short.endsWith(suffix) && short.length > suffix.length) short = short.dropLast(suffix.length)
        }
        return short
    }

    /** Lower case with the accents of Latin letters taken off, one character for one, so indexes stay put. */
    private fun fold(text: String): String = buildString(text.length) {
        for (char in text.lowercase()) append(ACCENTS[char] ?: char)
    }

    private inline fun String.indexOfFirst(from: Int, predicate: (Char) -> Boolean): Int {
        for (index in from until length) if (predicate(this[index])) return index
        return -1
    }

    private val ACCENTS: Map<Char, Char> = buildMap {
        fun add(letters: String, plain: Char) = letters.forEach { put(it, plain) }
        add("àáâãäåā", 'a')
        add("çćč", 'c')
        add("èéêëēė", 'e')
        add("ìíîïī", 'i')
        add("ñń", 'n')
        add("òóôõöøō", 'o')
        add("ùúûüū", 'u')
        add("ýÿ", 'y')
    }
}
