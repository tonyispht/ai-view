package app.aiview

/** Decides what is worth saying: each object once, without repeating a name too often. */
class Announcer(private val repeatMs: Long = 8000L) {
    private val spokenIds = HashSet<Int>()
    private val lastSaid = HashMap<String, Long>()

    fun reset() { spokenIds.clear(); lastSaid.clear() }

    /** Returns the sentence to speak now, or null. [visible] is (track id, label). */
    fun next(visible: List<Pair<Int, String>>, time: Long): String? {
        val fresh = visible.filter { (id, label) ->
            id !in spokenIds && time - (lastSaid[label] ?: -repeatMs) >= repeatMs
        }.map { it.second }.distinct().take(3)
        if (fresh.isEmpty()) return null
        val phrases = fresh.map { label ->
            val same = visible.filter { it.second == label }
            same.forEach { spokenIds.add(it.first) }
            lastSaid[label] = time
            if (same.size == 1) label else "${same.size} ${plural(label)}"
        }
        return phrases.joinToString(", ")
    }

    fun plural(label: String): String = when (label) {
        "person" -> "people"
        "mouse" -> "mice"
        "knife" -> "knives"
        "sheep", "skis", "scissors" -> label
        else -> if (listOf("s", "ch", "sh", "x").any { label.endsWith(it) }) "${label}es" else "${label}s"
    }
}
