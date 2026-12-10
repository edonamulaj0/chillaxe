package com.cyphera.chillaxe.dns

/**
 * Real bytes, not hand-made ones.
 *
 * Queries: IPv4/UDP packets captured on the loopback interface with an AF_PACKET
 * socket while Node's c-ares resolver (dns.Resolver) queried 127.0.0.1:53. The UDP
 * checksum field holds the loopback "partial checksum" value the kernel leaves
 * when offloading, exactly as captured.
 *
 * Answers: the same DNS messages sent to Cloudflare's resolver (as RFC 8484 wire
 * format), and its raw replies, captured in December 2026.
 */
object Fixtures {
    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** www.instagram.com, type A. */
    val INSTAGRAM_A_QUERY = hex(
        "4500003f54b240004011e7f97f0000017f000001b20d0035002bfe3e277e010000010000000000000377777709696e7374616772616d03636f6d0000010001",
    )
    val INSTAGRAM_A_ANSWER = hex(
        "277e818000010002000000000377777709696e7374616772616d03636f6d0000010001c00c0005000100000df600170f7a2d7034322d696e7374616772616d0463313072c010c02f0001000100000022000439910222",
    )

    /** youtube.com, type AAAA. */
    val YOUTUBE_AAAA_QUERY = hex(
        "450000390db8400040112efa7f0000017f000001c8c300350025fe3867a80100000100000000000007796f757475626503636f6d00001c0001",
    )
    val YOUTUBE_AAAA_ANSWER = hex(
        "67a88180000100040000000007796f757475626503636f6d00001c0001c00c001c00010000008900102607f8b040040c2300000000000000bec00c001c00010000008900102607f8b040040c23000000000000005bc00c001c00010000008900102607f8b040040c230000000000000088c00c001c00010000008900102607f8b040040c23000000000000005d",
    )

    /** example.com, type A. */
    val EXAMPLE_A_QUERY = hex(
        "4500003978a440004011c40d7f0000017f000001cc6700350025fe38b69c01000001000000000000076578616d706c6503636f6d0000010001",
    )
    val EXAMPLE_A_ANSWER = hex(
        "b69c81800001000200000000076578616d706c6503636f6d0000010001c00c000100010000005c0004ac4293f3c00c000100010000005c00046814179a",
    )

    /** web.whatsapp.com, type TXT. */
    val WHATSAPP_TXT_QUERY = hex(
        "4500003e94aa40004011a8027f0000017f000001ddb00035002afe3d463f010000010000000000000377656208776861747361707003636f6d0000100001",
    )
    val WHATSAPP_TXT_ANSWER = hex(
        "463f818000010002000000000377656208776861747361707003636f6d0000100001c00c0005000100000e100019066d6d782d64730363646e087768617473617070036e657400c02e0010000100001c20000e0d763d737066312061207e616c6c",
    )

    /**
     * The captured example.com DNS message wrapped in an IPv6/UDP header
     * (fd00::2 → fd00::1, port 40000 → 53). The container that captured the
     * fixtures had no IPv6, so this header is built, with a valid checksum.
     */
    val EXAMPLE_A_QUERY_V6: ByteArray by lazy {
        val dns = EXAMPLE_A_QUERY.copyOfRange(28, EXAMPLE_A_QUERY.size)
        val udpLen = 8 + dns.size
        val p = ByteArray(40 + udpLen)
        p[0] = 0x60
        p.put16(4, udpLen)
        p[6] = 17
        p[7] = 64
        p[8] = 0xfd.toByte(); p[23] = 2
        p[24] = 0xfd.toByte(); p[39] = 1
        p.put16(40, 40000)
        p.put16(42, 53)
        p.put16(44, udpLen)
        System.arraycopy(dns, 0, p, 48, dns.size)
        p.put16(46, PacketBuilder.transportChecksum(p, 6, 17, 40, udpLen))
        p
    }
}
