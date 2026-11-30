package com.nboard.ime

/**
 * Which letter keys sit next to each other. QWERTY and AZERTY are merged, so the answer does not depend on
 * which layout the user is on: a slip to a key that is adjacent on either layout counts as a plausible slip.
 */
internal object KeyProximity {
    private val layouts = listOf(
        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
        listOf("azertyuiop", "qsdfghjklm", "wxcvbn")
    )

    private val neighbours: Map<Char, Set<Char>> by lazy {
        val map = HashMap<Char, MutableSet<Char>>()
        for (rows in layouts) {
            for ((r, row) in rows.withIndex()) {
                for ((c, key) in row.withIndex()) {
                    val near = map.getOrPut(key) { HashSet() }
                    for (dr in -1..1) {
                        val other = rows.getOrNull(r + dr) ?: continue
                        for (dc in -1..1) {
                            if (dr == 0 && dc == 0) continue
                            other.getOrNull(c + dc)?.let(near::add)
                        }
                    }
                }
            }
        }
        map
    }

    fun adjacent(a: Char, b: Char): Boolean = neighbours[a.lowercaseChar()]?.contains(b.lowercaseChar()) == true
}
