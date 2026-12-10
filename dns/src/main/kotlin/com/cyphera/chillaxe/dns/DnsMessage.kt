package com.cyphera.chillaxe.dns

/** The first (and in practice only) question of a DNS query. */
class DnsQuery(
    val id: Int,
    val flags: Int,
    val name: String,
    val type: Int,
    val klass: Int,
    /** Offset just past the question, relative to the start of the message. */
    val questionEnd: Int,
) {
    val recursionDesired: Boolean get() = flags and 0x0100 != 0
    val opcode: Int get() = (flags ushr 11) and 0x0f
}

object DnsMessage {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val CLASS_IN = 1
    const val BLOCK_TTL = 60
    private const val HEADER = 12
    private const val MAX_NAME = 255

    /**
     * Parses a standard query with exactly one question. Returns null for responses,
     * other opcodes, more than one question, or anything malformed.
     */
    fun parseQuery(m: ByteArray, off: Int, len: Int): DnsQuery? {
        if (len < HEADER + 5 || off < 0 || off + len > m.size) return null
        val flags = m.u16(off + 2)
        if (flags and 0x8000 != 0) return null // a response, not a query
        val q = DnsQuery(0, flags, "", 0, 0, 0)
        if (q.opcode != 0) return null
        if (m.u16(off + 4) != 1) return null // QDCOUNT
        val nameEnd = IntArray(1)
        val name = readName(m, off, len, HEADER, nameEnd) ?: return null
        val p = nameEnd[0]
        if (p + 4 > len) return null
        return DnsQuery(m.u16(off), flags, name, m.u16(off + p), m.u16(off + p + 2), p + 4)
    }

    /**
     * Reads a (possibly compressed) name starting at [start] (relative to [off]).
     * [endOut] receives the offset just past the name as it appears in place.
     */
    private fun readName(m: ByteArray, off: Int, len: Int, start: Int, endOut: IntArray): String? {
        val sb = StringBuilder()
        var p = start
        var jumped = false
        var jumps = 0
        var total = 0
        while (true) {
            if (p >= len) return null
            val l = m[off + p].u8()
            when {
                l == 0 -> {
                    if (!jumped) endOut[0] = p + 1
                    break
                }
                l and 0xc0 == 0xc0 -> {
                    if (p + 1 >= len) return null
                    if (!jumped) endOut[0] = p + 2
                    val target = ((l and 0x3f) shl 8) or m[off + p + 1].u8()
                    if (target >= p || ++jumps > 16) return null // only backwards, no loops
                    p = target
                    jumped = true
                }
                l and 0xc0 != 0 -> return null // reserved label types
                else -> {
                    if (p + 1 + l > len) return null
                    total += l + 1
                    if (total > MAX_NAME) return null
                    if (sb.isNotEmpty()) sb.append('.')
                    for (i in 0 until l) {
                        sb.append((m[off + p + 1 + i].u8()).toChar().lowercaseChar())
                    }
                    p += 1 + l
                }
            }
        }
        return sb.toString()
    }

    /**
     * The answer for a blocked name: 0.0.0.0 for A, :: for AAAA, and an empty
     * NOERROR (no data) for every other type, such as HTTPS/SVCB records.
     * The question is copied from the query; additional records (EDNS) are dropped.
     */
    fun blockedResponse(m: ByteArray, off: Int, q: DnsQuery): ByteArray {
        val rdLen = when (q.type) {
            TYPE_A -> 4
            TYPE_AAAA -> 16
            else -> -1
        }
        val answer = if (rdLen > 0 && q.klass == CLASS_IN) 12 + rdLen else 0
        val out = ByteArray(q.questionEnd + answer)
        out.put16(0, q.id)
        // QR=1, opcode 0, RD copied, RA=1, RCODE=0
        out.put16(2, 0x8000 or (q.flags and 0x0100) or 0x0080)
        out.put16(4, 1)
        out.put16(6, if (answer > 0) 1 else 0)
        System.arraycopy(m, off + HEADER, out, HEADER, q.questionEnd - HEADER)
        if (answer > 0) {
            val a = q.questionEnd
            out.put16(a, 0xc00c) // pointer to the question name
            out.put16(a + 2, q.type)
            out.put16(a + 4, CLASS_IN)
            out.put32(a + 6, BLOCK_TTL.toLong())
            out.put16(a + 10, rdLen)
            // rdata stays all zeros: 0.0.0.0 or ::
        }
        return out
    }

    /** A SERVFAIL for [q], used when no upstream resolver answers. */
    fun servfail(m: ByteArray, off: Int, q: DnsQuery): ByteArray {
        val out = ByteArray(q.questionEnd)
        out.put16(0, q.id)
        out.put16(2, 0x8000 or (q.flags and 0x0100) or 0x0080 or 2)
        out.put16(4, 1)
        System.arraycopy(m, off + HEADER, out, HEADER, q.questionEnd - HEADER)
        return out
    }

    /** True if [resp] looks like the answer to [q]: same ID, QR set. */
    fun isResponseTo(q: DnsQuery, resp: ByteArray, len: Int): Boolean =
        len >= HEADER && len <= resp.size && resp.u16(0) == q.id && resp.u16(2) and 0x8000 != 0

    /** The TC (truncated) bit: the answer needs a TCP retry. */
    fun isTruncated(resp: ByteArray, len: Int): Boolean = len >= HEADER && resp.u16(2) and 0x0200 != 0
}
