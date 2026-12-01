package dev.dsh.mobile.mesh.data

/**
 * The preview's lines as immutable, fixed-size chunks.
 *
 * Paging used to append with `existing + next`, copying every already loaded line on each page —
 * quadratic over a long file. Chunks make an append copy only the chunk list (one entry per
 * [CHUNK_LINES] lines), while [get] stays O(1) and `subList` (used for comment excerpts) stays a
 * view. The structure is immutable, so the UI keeps reading a stable snapshot with no locking.
 *
 * Equality is identity on purpose: [PreviewState.Text] is published through a StateFlow, and a
 * structural comparison of every loaded line on each page would reintroduce the same cost.
 */
class PreviewLines private constructor(
    private val chunks: List<List<String>>,
    private val lineCount: Int,
) : AbstractList<String>() {
    override val size: Int get() = lineCount

    override fun get(index: Int): String {
        require(index in 0 until lineCount) { "index $index out of bounds for $lineCount lines" }
        return chunks[index / CHUNK_LINES][index % CHUNK_LINES]
    }

    /** Append the next page; the last partial chunk is filled before a new one starts. */
    fun append(lines: List<String>): PreviewLines {
        if (lines.isEmpty()) return this
        val last = chunks.lastOrNull()
        val updated = if (last != null && last.size < CHUNK_LINES) {
            val take = minOf(CHUNK_LINES - last.size, lines.size)
            chunks.dropLast(1) + listOf(last + lines.subList(0, take)) +
                lines.subList(take, lines.size).chunked(CHUNK_LINES)
        } else {
            chunks + lines.chunked(CHUNK_LINES)
        }
        return PreviewLines(updated, lineCount + lines.size)
    }

    override fun equals(other: Any?): Boolean = this === other

    override fun hashCode(): Int = System.identityHashCode(this)

    companion object {
        internal const val CHUNK_LINES = 256

        val EMPTY = PreviewLines(emptyList(), 0)

        fun of(lines: List<String>): PreviewLines =
            if (lines.isEmpty()) EMPTY else PreviewLines(lines.chunked(CHUNK_LINES), lines.size)
    }
}
