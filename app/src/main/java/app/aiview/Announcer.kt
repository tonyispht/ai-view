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

    fun plural(label: String): String {
        val last = label.substringAfterLast(' ')
        val start = label.dropLast(last.length)
        return start + when {
            last == "person" -> "people"
            last == "mouse" -> "mice"
            last == "goose" -> "geese"
            last == "knife" -> "knives"
            last in SAME -> last
            last in ES -> "${last}es"
            last.length > 1 && last.endsWith("y") && last[last.length - 2] !in "aeiou" -> "${last.dropLast(1)}ies"
            listOf("s", "ch", "sh", "x").any { last.endsWith(it) } -> "${last}es"
            else -> "${last}s"
        }
    }

    private companion object {
        /** Words that do not change in the plural. */
        val SAME = setOf(
            "sheep", "skis", "scissors", "deer", "fish", "goldfish", "jellyfish", "shrimp", "sushi",
            "glasses", "headphones", "pliers", "chopsticks", "binoculars", "greens", "beans", "nuts",
            "chips", "fries", "rolls", "cookies", "noodles", "cosmetics", "rice", "bread", "broccoli"
        )
        val ES = setOf("tomato", "potato", "mango")
    }
}
