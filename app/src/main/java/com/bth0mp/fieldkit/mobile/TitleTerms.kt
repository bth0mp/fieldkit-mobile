package com.bth0mp.fieldkit.mobile

import java.lang.ref.SoftReference

// Ask library compares every title of every archive with the question. Reading a title list takes about
// three seconds per million entries on a PC, so the words of each title are kept after the first question.
// Memory only: bound to the edition, never written, and released when the system needs the memory.
internal object TitleTerms {
    // Title words kept across all archives, at eight bytes each plus six per title.
    // An archive that does not fit is read again for every question. It never pushes another one out,
    // because every question goes through every archive.
    // The limit is for what is kept. While one list is being read, its words sit in a growing array and are
    // copied once at the end, so for that moment up to twice that archive's share is in use on top of it.
    // Only one list is read at a time.
    var limit = 2_000_000
    // Times a title list was read in order to keep it.
    var reads = 0
        private set
    private const val INDEX_BITS = 24
    private const val PLACE = (1L shl INDEX_BITS) - 1
    // A null value marks an edition that did not fit.
    private val kept = HashMap<String, SoftReference<Titles>?>()

    val editions get() = synchronized(kept) { kept.values.count { it?.get() != null } }
    val words get() = synchronized(kept) { held() }
    fun clear() = synchronized(kept) { kept.clear(); reads = 0 }

    private fun held() = kept.values.sumOf { it?.get()?.words?.size ?: 0 }

    class Picked(val entries: List<Int>, val more: Boolean)

    // One title list is read at a time, so two archives are never measured against the same free room.
    private val reading = java.util.concurrent.locks.ReentrantLock()

    private class Known(val titles: Titles?)

    // Null when nothing is known about this edition, or its kept titles were released.
    private fun known(stamp: String): Known? = synchronized(kept) {
        if (stamp !in kept) return null
        val reference = kept[stamp] ?: return Known(null)
        reference.get()?.let { Known(it) }
    }

    // Places in the directory of the best titles for these question words, best first.
    // Null when this archive's titles are not kept: the caller reads the list itself.
    fun pick(archive: Archive, all: Set<String>, required: Set<String>, keep: Int, checkActive: () -> Unit): Picked? {
        if (limit <= 0) return null
        val stamp = archive.stamp()
        known(stamp)?.let { return it.titles?.pick(all, required, keep) }
        // While another list is being read, this question reads its list the plain way and keeps nothing.
        if (!reading.tryLock()) return null
        try {
            known(stamp)?.let { return it.titles?.pick(all, required, keep) }
            val room = synchronized(kept) {
                kept.entries.removeAll { it.value != null && it.value?.get() == null }
                reads++
                limit - held()
            }
            val titles = read(archive, room, checkActive)
            synchronized(kept) { kept[stamp] = titles?.let { SoftReference(it) } }
            return titles?.pick(all, required, keep)
        } finally { reading.unlock() }
    }

    // One sorted number per title word: 39 bits of the word's hash, then the title's number in reading order.
    // Two words with the same hash can only add a candidate, and every candidate's text is read and scored again.
    private class Titles(val words: LongArray, val places: IntArray, val sizes: ShortArray) {
        // The first position whose number is at least `value`, or greater than it.
        private fun first(value: Long, orEqual: Boolean): Int {
            var low = 0
            var high = words.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (words[mid] < value || (!orEqual && words[mid] == value)) low = mid + 1 else high = mid
            }
            return low
        }

        private fun title(at: Int) = (words[at] and PLACE).toInt()

        // Each word's titles are in directory order. Walk them together, so a word that is in most titles
        // costs time but no memory, and equal ranks stay in directory order.
        fun pick(all: Set<String>, required: Set<String>, keep: Int): Picked {
            val terms = all.toList()
            val needed = BooleanArray(terms.size) { terms[it] in required }
            val at = IntArray(terms.size) { first(hash(terms[it]) shl INDEX_BITS, true) }
            val end = IntArray(terms.size) { first((hash(terms[it]) shl INDEX_BITS) or PLACE, false) }
            val best = ArrayList<Pair<Int, Int>>(keep + 1)
            var matched = 0
            while (true) {
                var next = Int.MAX_VALUE
                for (i in terms.indices) if (at[i] < end[i]) next = minOf(next, title(at[i]))
                if (next == Int.MAX_VALUE) break
                var shared = 0
                var overlap = 0
                for (i in terms.indices) if (at[i] < end[i] && title(at[i]) == next) {
                    shared++
                    if (needed[i]) overlap++
                    while (at[i] < end[i] && title(at[i]) == next) at[i]++
                }
                if (overlap == 0) continue
                matched++
                val size = sizes[next].toInt()
                val rank = titleRank(size, overlap, shared == size)
                if (best.size == keep && rank <= best.last().second) continue
                var place = best.size
                while (place > 0 && best[place - 1].second < rank) place--
                best.add(place, next to rank)
                if (best.size > keep) best.removeAt(keep)
            }
            return Picked(best.map { places[it.first] }, matched > keep)
        }
    }

    private class Full : RuntimeException() {
        override fun fillInStackTrace() = this
    }

    private fun read(archive: Archive, room: Int, checkActive: () -> Unit): Titles? {
        var words = LongArray(4096)
        var places = IntArray(1024)
        var sizes = ShortArray(1024)
        var used = 0
        var count = 0
        try {
            archive.scanTitles("", Int.MAX_VALUE, checkActive) { item, next ->
                val title = titleTerms(item.name).toSet()
                if (title.isEmpty()) return@scanTitles
                if (used + title.size > room || count > PLACE) throw Full()
                if (count == places.size) {
                    places = places.copyOf(count * 2)
                    sizes = sizes.copyOf(count * 2)
                }
                places[count] = next - 1
                sizes[count] = title.size.toShort()
                for (word in title) {
                    // Never grown past the room that is left. The sorted copy at the end is extra for a moment.
                    if (used == words.size) words = words.copyOf(minOf(used * 2, room))
                    words[used++] = (hash(word) shl INDEX_BITS) or count.toLong()
                }
                count++
            }
        } catch (_: Full) { return null }
        return Titles(words.copyOf(used).apply { sort() }, places.copyOf(count), sizes.copyOf(count))
    }

    private fun hash(word: String): Long {
        var h = 0xcbf29ce484222325uL.toLong()
        for (c in word) h = (h xor c.code.toLong()) * 0x100000001b3L
        h = (h xor (h ushr 33)) * 0xff51afd7ed558ccduL.toLong()
        return (h xor (h ushr 33)) ushr 25
    }
}
