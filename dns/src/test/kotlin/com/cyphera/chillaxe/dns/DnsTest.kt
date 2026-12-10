package com.cyphera.chillaxe.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class DomainMatcherTest {
    private val m = DomainMatcher(userBanned = setOf("youtube.com"))

    @Test fun matchesDomainAndSubdomains() {
        assertEquals(Verdict.BLOCK_SITE, m.decide("instagram.com"))
        assertEquals(Verdict.BLOCK_SITE, m.decide("www.instagram.com"))
        assertEquals(Verdict.BLOCK_SITE, m.decide("scontent-ams2-1.cdninstagram.com"))
        assertEquals(Verdict.BLOCK_SITE, m.decide("m.youtube.com"))
        assertEquals(Verdict.ALLOW, m.decide("example.com"))
        // Only whole labels match: notinstagram.com is a different site.
        assertEquals(Verdict.ALLOW, m.decide("notinstagram.com"))
        assertEquals(Verdict.ALLOW, m.decide("instagram.com.example.org"))
    }

    @Test fun caseAndTrailingDot() {
        assertEquals(Verdict.BLOCK_SITE, m.decide("WWW.TikTok.COM."))
        assertEquals(Verdict.BLOCK_SITE, m.decide("t.co."))
        assertEquals(Verdict.ALLOW, m.decide(""))
        assertEquals(Verdict.ALLOW, m.decide("."))
    }

    @Test fun overridesBeatBlocks() {
        assertEquals(Verdict.ALLOW, m.decide("web.whatsapp.com"))
        assertEquals(Verdict.ALLOW, m.decide("mmg.whatsapp.net"))
        assertEquals(Verdict.ALLOW, m.decide("wa.me"))
        assertEquals(Verdict.ALLOW, m.decide("cdn.viber.com"))
        // Even if the owner bans them, or a hard ban overlaps, messaging stays allowed.
        val strict = DomainMatcher(userBanned = setOf("whatsapp.net"), hardBanned = HardBanDomains.DOMAINS + "viber.io")
        assertEquals(Verdict.ALLOW, strict.decide("g.whatsapp.net"))
        assertEquals(Verdict.ALLOW, strict.decide("viber.io"))
        // A narrow override for one exact host doesn't open its parent.
        val narrow = DomainMatcher(emptySet(), allowed = AlwaysAllowedDomains.DOMAINS + "graph.facebook.com")
        assertEquals(Verdict.ALLOW, narrow.decide("graph.facebook.com"))
        assertEquals(Verdict.BLOCK_SITE, narrow.decide("www.facebook.com"))
    }

    @Test fun dohHostsAreBlocked() {
        assertEquals(Verdict.BLOCK_DOH, m.decide("cloudflare-dns.com"))
        assertEquals(Verdict.BLOCK_DOH, m.decide("chrome.cloudflare-dns.com"))
        assertEquals(Verdict.BLOCK_DOH, m.decide("dns.google"))
        assertEquals(Verdict.BLOCK_DOH, m.decide("abc123.dns.nextdns.io"))
        for (h in listOf("dns.quad9.net", "doh.opendns.com", "doh.cleanbrowsing.org", "dns.adguard-dns.com", "doh.mullvad.net")) {
            assertEquals(h, Verdict.BLOCK_DOH, m.decide(h))
        }
        assertEquals(Verdict.ALLOW, m.decide("google.com"))
    }

    @Test fun hardBansCantBeRemoved() {
        assertTrue(DomainMatcher.isHardBanned("instagram.com"))
        assertTrue(DomainMatcher.isHardBanned("Help.Instagram.com."))
        assertFalse(DomainMatcher.isHardBanned("youtube.com"))
        // Hard bans stay blocked whatever the owner's own list says.
        assertEquals(Verdict.BLOCK_SITE, DomainMatcher(emptySet()).decide("reddit.com"))
    }

    @Test fun userInputBecomesADomain() {
        assertEquals("youtube.com", Domains.fromUserInput("https://www.YouTube.com/watch?v=1"))
        assertEquals("news.example.org", Domains.fromUserInput("news.example.org:8443/a"))
        assertEquals("example.com", Domains.fromUserInput("*.example.com"))
        assertNull(Domains.fromUserInput("not a site"))
        assertNull(Domains.fromUserInput("localhost"))
        assertNull(Domains.fromUserInput(""))
        assertNull(Domains.fromUserInput("1.2.3.4"))
    }
}

class DnsParsingTest {

    private fun dnsOf(packet: ByteArray) = packet.copyOfRange(28, packet.size)

    @Test fun parsesRealQueries() {
        val cases = listOf(
            Fixtures.INSTAGRAM_A_QUERY to ("www.instagram.com" to DnsMessage.TYPE_A),
            Fixtures.YOUTUBE_AAAA_QUERY to ("youtube.com" to DnsMessage.TYPE_AAAA),
            Fixtures.EXAMPLE_A_QUERY to ("example.com" to DnsMessage.TYPE_A),
            Fixtures.WHATSAPP_TXT_QUERY to ("web.whatsapp.com" to 16),
        )
        for ((packet, expected) in cases) {
            val ip = IpPacket.parse(packet, packet.size)!!
            assertEquals(4, ip.version)
            assertEquals(IpPacket.UDP, ip.protocol)
            val udp = UdpDatagram.parse(ip)!!
            assertEquals(53, udp.dstPort)
            val q = DnsMessage.parseQuery(packet, udp.dataOffset, udp.dataLength)!!
            assertEquals(expected.first, q.name)
            assertEquals(expected.second, q.type)
            assertEquals(DnsMessage.CLASS_IN, q.klass)
            assertTrue(q.recursionDesired)
        }
    }

    @Test fun parsesIpv6() {
        val p = Fixtures.EXAMPLE_A_QUERY_V6
        val ip = IpPacket.parse(p, p.size)!!
        assertEquals(6, ip.version)
        val udp = UdpDatagram.parse(ip)!!
        assertEquals("example.com", DnsMessage.parseQuery(p, udp.dataOffset, udp.dataLength)!!.name)
        // The checksum we built verifies (sums to zero including the checksum field).
        assertEquals(0, PacketBuilder.transportChecksum(p, 6, 17, 40, p.size - 40).let { if (it == 0xffff) 0 else it })
    }

    @Test fun responsesAreNotQueries() {
        val a = Fixtures.EXAMPLE_A_ANSWER
        assertNull(DnsMessage.parseQuery(a, 0, a.size))
    }

    @Test fun recognisesMatchingAnswers() {
        val q = DnsMessage.parseQuery(dnsOf(Fixtures.EXAMPLE_A_QUERY), 0, Fixtures.EXAMPLE_A_QUERY.size - 28)!!
        assertTrue(DnsMessage.isResponseTo(q, Fixtures.EXAMPLE_A_ANSWER, Fixtures.EXAMPLE_A_ANSWER.size))
        assertFalse(DnsMessage.isResponseTo(q, Fixtures.INSTAGRAM_A_ANSWER, Fixtures.INSTAGRAM_A_ANSWER.size))
        assertFalse(DnsMessage.isTruncated(Fixtures.EXAMPLE_A_ANSWER, Fixtures.EXAMPLE_A_ANSWER.size))
    }

    @Test fun compressionPointersInQuestionsAreHandledSafely() {
        // A pointer to itself (a loop) and a forward pointer are both rejected.
        val loop = Fixtures.hex("123401000001000000000000c00c00010001")
        assertNull(DnsMessage.parseQuery(loop, 0, loop.size))
        val forward = Fixtures.hex("123401000001000000000000c01000010001")
        assertNull(DnsMessage.parseQuery(forward, 0, forward.size))
    }
}

class DnsHandlerTest {
    private var blocked = 0
    private val handler = DnsPacketHandler({ DomainMatcher(setOf("youtube.com")) }, { if (it == Verdict.BLOCK_SITE) blocked++ })

    private fun reply(packet: ByteArray): ByteArray {
        val a = handler.handle(packet, packet.size)
        assertTrue("expected a reply, got $a", a is TunnelAction.Reply)
        return (a as TunnelAction.Reply).packet
    }

    /** IP and UDP checksums of a built packet verify, and lengths are consistent. */
    private fun assertValidUdp(p: ByteArray) {
        val ip = IpPacket.parse(p, p.size)!!
        if (ip.version == 4) assertEquals(0, PacketBuilder.checksum(p, 0, 20, 0))
        val udp = UdpDatagram.parse(ip)!!
        assertEquals(p.size, udp.dataOffset + udp.dataLength)
        val c = PacketBuilder.transportChecksum(p, ip.version, 17, ip.payloadOffset, ip.payloadLength)
        assertTrue(c == 0 || c == 0xffff)
    }

    @Test fun blockedARecordIsZeroes() {
        val p = reply(Fixtures.INSTAGRAM_A_QUERY)
        assertValidUdp(p)
        val ip = IpPacket.parse(p, p.size)!!
        val q = IpPacket.parse(Fixtures.INSTAGRAM_A_QUERY, Fixtures.INSTAGRAM_A_QUERY.size)!!
        // Addresses and ports are swapped.
        assertArrayEquals(q.dst(), ip.src())
        assertArrayEquals(q.src(), ip.dst())
        val udp = UdpDatagram.parse(ip)!!
        assertEquals(53, udp.srcPort)
        assertEquals(UdpDatagram.parse(q)!!.srcPort, udp.dstPort)
        val dns = p.copyOfRange(udp.dataOffset, p.size)
        assertEquals(0x277e, dns.u16(0)) // same ID
        assertEquals(0x8180, dns.u16(2)) // QR, RD, RA, NOERROR
        assertEquals(1, dns.u16(6)) // one answer
        assertArrayEquals(ByteArray(4), dns.copyOfRange(dns.size - 4, dns.size)) // 0.0.0.0
        assertEquals(1, blocked)
    }

    @Test fun blockedAaaaRecordIsUnspecified() {
        val p = reply(Fixtures.YOUTUBE_AAAA_QUERY)
        assertValidUdp(p)
        val udp = UdpDatagram.parse(IpPacket.parse(p, p.size)!!)!!
        val dns = p.copyOfRange(udp.dataOffset, p.size)
        assertEquals(DnsMessage.TYPE_AAAA, dns.u16(dns.size - 28 + 2))
        assertArrayEquals(ByteArray(16), dns.copyOfRange(dns.size - 16, dns.size)) // ::
    }

    @Test fun blockedOtherTypesGetNoData() {
        val m = DnsPacketHandler({ DomainMatcher(setOf("whatsapp.com"), allowed = emptySet()) })
        val a = m.handle(Fixtures.WHATSAPP_TXT_QUERY, Fixtures.WHATSAPP_TXT_QUERY.size) as TunnelAction.Reply
        val udp = UdpDatagram.parse(IpPacket.parse(a.packet, a.packet.size)!!)!!
        val dns = a.packet.copyOfRange(udp.dataOffset, a.packet.size)
        assertEquals(0, dns.u16(6))
        assertEquals(0x8180, dns.u16(2))
    }

    @Test fun allowedQueryIsForwardedAndAnswerWrapped() {
        val a = handler.handle(Fixtures.EXAMPLE_A_QUERY, Fixtures.EXAMPLE_A_QUERY.size)
        assertTrue(a is TunnelAction.Forward)
        val pending = (a as TunnelAction.Forward).pending
        assertArrayEquals(Fixtures.EXAMPLE_A_QUERY.copyOfRange(28, Fixtures.EXAMPLE_A_QUERY.size), pending.message)
        val p = handler.replyFor(pending, Fixtures.EXAMPLE_A_ANSWER)
        assertValidUdp(p)
        val udp = UdpDatagram.parse(IpPacket.parse(p, p.size)!!)!!
        assertArrayEquals(Fixtures.EXAMPLE_A_ANSWER, p.copyOfRange(udp.dataOffset, p.size))
        assertEquals(0, blocked)
    }

    @Test fun forwardedIpv6AnswerIsValid() {
        val a = handler.handle(Fixtures.EXAMPLE_A_QUERY_V6, Fixtures.EXAMPLE_A_QUERY_V6.size) as TunnelAction.Forward
        val p = handler.replyFor(a.pending, Fixtures.EXAMPLE_A_ANSWER)
        assertEquals(6, IpPacket.parse(p, p.size)!!.version)
        assertValidUdp(p)
    }

    @Test fun mismatchedOrMissingAnswerBecomesServfail() {
        val a = handler.handle(Fixtures.EXAMPLE_A_QUERY, Fixtures.EXAMPLE_A_QUERY.size) as TunnelAction.Forward
        for (bad in listOf(null, Fixtures.INSTAGRAM_A_ANSWER, ByteArray(DnsPacketHandler.MAX_UDP_REPLY + 1))) {
            val p = handler.replyFor(a.pending, bad)
            val udp = UdpDatagram.parse(IpPacket.parse(p, p.size)!!)!!
            val dns = p.copyOfRange(udp.dataOffset, p.size)
            assertEquals(0xb69c, dns.u16(0))
            assertEquals(2, dns.u16(2) and 0x0f) // SERVFAIL
        }
    }

    @Test fun forwardSurvivesBufferReuse() {
        val buf = Fixtures.EXAMPLE_A_QUERY.copyOf(2048)
        val a = handler.handle(buf, Fixtures.EXAMPLE_A_QUERY.size) as TunnelAction.Forward
        buf.fill(0)
        val p = handler.replyFor(a.pending, Fixtures.EXAMPLE_A_ANSWER)
        assertValidUdp(p)
    }

    @Test fun tcpToResolversIsReset() {
        // A SYN to 1.1.1.1:443 from 10.111.222.2:50000.
        val syn = Fixtures.hex("450000280001400040060000" + "0a6fde02" + "01010101" + "c35001bb" + "00000064" + "00000000" + "5002ffff00000000")
        val p = reply(syn)
        val ip = IpPacket.parse(p, p.size)!!
        val tcp = TcpSegment.parse(ip)!!
        assertTrue(tcp.isRst)
        assertEquals(443, tcp.srcPort)
        assertEquals(50000, tcp.dstPort)
        assertEquals(0x65L, tcp.ack)
        assertEquals(0, PacketBuilder.checksum(p, 0, 20, 0))
        assertEquals(0, PacketBuilder.transportChecksum(p, 4, 6, 20, 20))
        // A RST is never answered.
        val rst = syn.copyOf().also { it[33] = TcpSegment.RST.toByte() }
        assertEquals(TunnelAction.Drop, handler.handle(rst, rst.size))
    }

    @Test fun nonDnsUdpIsDropped() {
        val quic = Fixtures.EXAMPLE_A_QUERY.copyOf().also { it.put16(22, 443) }
        assertEquals(TunnelAction.Drop, handler.handle(quic, quic.size))
    }

    @Test fun malformedPacketsNeverCrash() {
        val r = Random(42)
        val base = listOf(Fixtures.INSTAGRAM_A_QUERY, Fixtures.EXAMPLE_A_QUERY_V6, Fixtures.WHATSAPP_TXT_QUERY)
        repeat(20_000) { i ->
            val src = base[i % base.size]
            val p = src.copyOf()
            repeat(1 + r.nextInt(4)) { p[r.nextInt(p.size)] = r.nextInt(256).toByte() }
            val len = if (r.nextInt(4) == 0) r.nextInt(p.size + 1) else p.size
            val a = handler.handle(p, len)
            if (a is TunnelAction.Forward) handler.replyFor(a.pending, ByteArray(r.nextInt(64)).also(r::nextBytes))
        }
        for (len in 0..60) {
            handler.handle(ByteArray(len), len)
            handler.handle(ByteArray(len) { 0x45 }, len)
            handler.handle(ByteArray(len) { 0x60 }, len)
        }
        assertEquals(TunnelAction.Drop, handler.handle(ByteArray(10), 20)) // length beyond buffer
        assertNotNull(handler)
    }
}
