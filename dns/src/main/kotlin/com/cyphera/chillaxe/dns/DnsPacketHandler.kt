package com.cyphera.chillaxe.dns

/** What to do with one packet read from the tunnel. */
sealed interface TunnelAction {
    /** Ignore it. */
    data object Drop : TunnelAction

    /** Write this packet back into the tunnel. */
    class Reply(val packet: ByteArray) : TunnelAction

    /** Ask the upstream resolver, then call [DnsPacketHandler.replyFor]. */
    class Forward(val pending: PendingQuery) : TunnelAction
}

/** An allowed query waiting for the upstream answer. Holds only what's needed to reply. */
class PendingQuery internal constructor(
    internal val ip: IpPacket,
    internal val udp: UdpDatagram,
    internal val query: DnsQuery,
    /** The DNS message to send upstream, as received. */
    val message: ByteArray,
)

/**
 * Turns tunnel packets into actions. Only DNS reaches the tunnel (the VPN routes just
 * its own resolver address and known public resolver IPs), so:
 *  - UDP to port 53: parsed as DNS; blocked names are answered here, others forwarded.
 *  - TCP to anything (DoH on 443, DoT on 853, DNS over TCP): reset, so clients fail
 *    fast and fall back to plain DNS through this filter.
 *  - Everything else (QUIC, ICMP, fragments, unknown): dropped.
 * Nothing about the query is stored or logged; [onBlocked] only counts.
 */
class DnsPacketHandler(
    private val matcher: () -> DomainMatcher,
    private val onBlocked: (Verdict) -> Unit = {},
) {
    fun handle(buf: ByteArray, length: Int): TunnelAction {
        val ip = IpPacket.parse(buf, length) ?: return TunnelAction.Drop
        return when (ip.protocol) {
            IpPacket.UDP -> handleUdp(ip)
            IpPacket.TCP -> {
                val tcp = TcpSegment.parse(ip) ?: return TunnelAction.Drop
                if (tcp.isRst) TunnelAction.Drop else TunnelAction.Reply(PacketBuilder.tcpReset(ip, tcp))
            }
            else -> TunnelAction.Drop
        }
    }

    private fun handleUdp(ip: IpPacket): TunnelAction {
        val udp = UdpDatagram.parse(ip) ?: return TunnelAction.Drop
        if (udp.dstPort != 53) return TunnelAction.Drop
        val q = DnsMessage.parseQuery(ip.buf, udp.dataOffset, udp.dataLength) ?: return TunnelAction.Drop
        val verdict = matcher().decide(q.name)
        if (verdict != Verdict.ALLOW) {
            onBlocked(verdict)
            val answer = DnsMessage.blockedResponse(ip.buf, udp.dataOffset, q)
            return TunnelAction.Reply(PacketBuilder.udpReply(ip, udp, answer))
        }
        val message = ip.buf.copyOfRange(udp.dataOffset, udp.dataOffset + udp.dataLength)
        // The read buffer is reused by the caller, so keep a private copy of the packet.
        val own = ip.buf.copyOf(ip.payloadOffset + ip.payloadLength)
        val ipCopy = IpPacket.parse(own, own.size) ?: return TunnelAction.Drop
        val udpCopy = UdpDatagram.parse(ipCopy) ?: return TunnelAction.Drop
        return TunnelAction.Forward(PendingQuery(ipCopy, udpCopy, q, message))
    }

    /**
     * The tunnel packet carrying the upstream answer, or a SERVFAIL when [response] is
     * null, doesn't match the query, or is too large to hand back over UDP.
     */
    fun replyFor(p: PendingQuery, response: ByteArray?, length: Int = response?.size ?: 0): ByteArray {
        val ok = response != null && length <= MAX_UDP_REPLY && DnsMessage.isResponseTo(p.query, response, length)
        return if (ok) {
            PacketBuilder.udpReply(p.ip, p.udp, response, length)
        } else {
            PacketBuilder.udpReply(p.ip, p.udp, DnsMessage.servfail(p.message, 0, p.query))
        }
    }

    companion object {
        /** Largest answer passed back over UDP; the tunnel MTU is set above this. */
        const val MAX_UDP_REPLY = 8192
    }
}
