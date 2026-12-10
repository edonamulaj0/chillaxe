package com.cyphera.chillaxe.dns

/**
 * Minimal IPv4/IPv6 + UDP/TCP parsing and building for the DNS tunnel.
 * Pure and allocation-light. Every parse returns null on anything malformed;
 * nothing here throws on bad input.
 */
class IpPacket private constructor(
    val buf: ByteArray,
    val version: Int,
    /** Transport protocol: 17 UDP, 6 TCP, others are dropped. */
    val protocol: Int,
    val srcOffset: Int,
    val dstOffset: Int,
    val addrLen: Int,
    val payloadOffset: Int,
    val payloadLength: Int,
) {
    fun src(): ByteArray = buf.copyOfRange(srcOffset, srcOffset + addrLen)
    fun dst(): ByteArray = buf.copyOfRange(dstOffset, dstOffset + addrLen)

    companion object {
        const val UDP = 17
        const val TCP = 6

        fun parse(buf: ByteArray, length: Int): IpPacket? {
            if (length < 1 || length > buf.size) return null
            return when (buf[0].u8() ushr 4) {
                4 -> parseV4(buf, length)
                6 -> parseV6(buf, length)
                else -> null
            }
        }

        private fun parseV4(b: ByteArray, len: Int): IpPacket? {
            if (len < 20) return null
            val ihl = (b[0].u8() and 0x0f) * 4
            val total = b.u16(2)
            if (ihl < 20 || total < ihl || total > len) return null
            val fragment = b.u16(6) and 0x3fff // MF flag + offset
            if (fragment != 0) return null // fragments aren't DNS we can answer
            return IpPacket(b, 4, b[9].u8(), 12, 16, 4, ihl, total - ihl)
        }

        private fun parseV6(b: ByteArray, len: Int): IpPacket? {
            if (len < 40) return null
            val payload = b.u16(4)
            if (40 + payload > len) return null
            // Extension headers are not followed: such packets are reported with their
            // next-header value and dropped by the handler.
            return IpPacket(b, 6, b[6].u8(), 8, 24, 16, 40, payload)
        }
    }
}

class UdpDatagram(val srcPort: Int, val dstPort: Int, val dataOffset: Int, val dataLength: Int) {
    companion object {
        fun parse(ip: IpPacket): UdpDatagram? {
            if (ip.protocol != IpPacket.UDP || ip.payloadLength < 8) return null
            val o = ip.payloadOffset
            val len = ip.buf.u16(o + 4)
            if (len < 8 || len > ip.payloadLength) return null
            return UdpDatagram(ip.buf.u16(o), ip.buf.u16(o + 2), o + 8, len - 8)
        }
    }
}

class TcpSegment(val srcPort: Int, val dstPort: Int, val seq: Long, val ack: Long, val flags: Int, val dataLength: Int) {
    val isRst: Boolean get() = flags and RST != 0
    val isSyn: Boolean get() = flags and SYN != 0
    val isFin: Boolean get() = flags and FIN != 0

    companion object {
        const val FIN = 0x01
        const val SYN = 0x02
        const val RST = 0x04
        const val ACK = 0x10

        fun parse(ip: IpPacket): TcpSegment? {
            if (ip.protocol != IpPacket.TCP || ip.payloadLength < 20) return null
            val o = ip.payloadOffset
            val dataOff = (ip.buf[o + 12].u8() ushr 4) * 4
            if (dataOff < 20 || dataOff > ip.payloadLength) return null
            return TcpSegment(
                ip.buf.u16(o), ip.buf.u16(o + 2), ip.buf.u32(o + 4), ip.buf.u32(o + 8),
                ip.buf[o + 13].u8(), ip.payloadLength - dataOff,
            )
        }
    }
}

object PacketBuilder {
    /** A UDP reply to [req]: addresses and ports swapped, [data] as payload. */
    fun udpReply(req: IpPacket, udp: UdpDatagram, data: ByteArray, dataLen: Int = data.size): ByteArray {
        val udpLen = 8 + dataLen
        val out = header(req, IpPacket.UDP, udpLen)
        val o = out.size - udpLen
        out.put16(o, udp.dstPort)
        out.put16(o + 2, udp.srcPort)
        out.put16(o + 4, udpLen)
        System.arraycopy(data, 0, out, o + 8, dataLen)
        var sum = transportChecksum(out, req.version, IpPacket.UDP, o, udpLen)
        if (sum == 0) sum = 0xffff // UDP: zero means "no checksum"
        out.put16(o + 6, sum)
        return out
    }

    /** A TCP RST+ACK refusing [tcp], so the client fails fast instead of timing out. */
    fun tcpReset(req: IpPacket, tcp: TcpSegment): ByteArray {
        val len = 20
        val out = header(req, IpPacket.TCP, len)
        val o = out.size - len
        out.put16(o, tcp.dstPort)
        out.put16(o + 2, tcp.srcPort)
        val ackFor = (if (tcp.isSyn) 1 else 0) + (if (tcp.isFin) 1 else 0) + tcp.dataLength
        val seq = if (tcp.flags and TcpSegment.ACK != 0) tcp.ack else 0L
        out.put32(o + 4, seq)
        out.put32(o + 8, (tcp.seq + ackFor) and 0xffffffffL)
        out[o + 12] = (5 shl 4).toByte()
        out[o + 13] = (TcpSegment.RST or TcpSegment.ACK).toByte()
        out.put16(o + 14, 0) // window
        out.put16(o + 16, transportChecksum(out, req.version, IpPacket.TCP, o, len))
        return out
    }

    /** IP header for a reply to [req]; leaves room for [transportLen] bytes after it. */
    private fun header(req: IpPacket, protocol: Int, transportLen: Int): ByteArray {
        return if (req.version == 4) {
            val out = ByteArray(20 + transportLen)
            out[0] = 0x45
            out.put16(2, 20 + transportLen)
            out.put16(6, 0x4000) // don't fragment
            out[8] = 64
            out[9] = protocol.toByte()
            System.arraycopy(req.buf, req.dstOffset, out, 12, 4)
            System.arraycopy(req.buf, req.srcOffset, out, 16, 4)
            out.put16(10, checksum(out, 0, 20, 0))
            out
        } else {
            val out = ByteArray(40 + transportLen)
            out[0] = 0x60
            out.put16(4, transportLen)
            out[6] = protocol.toByte()
            out[7] = 64
            System.arraycopy(req.buf, req.dstOffset, out, 8, 16)
            System.arraycopy(req.buf, req.srcOffset, out, 24, 16)
            out
        }
    }

    /** Transport checksum including the IPv4 or IPv6 pseudo-header. */
    fun transportChecksum(pkt: ByteArray, version: Int, protocol: Int, offset: Int, length: Int): Int {
        var sum = 0L
        if (version == 4) {
            sum += sumWords(pkt, 12, 8)
            sum += protocol
            sum += length
        } else {
            sum += sumWords(pkt, 8, 32)
            sum += (length ushr 16) + (length and 0xffff)
            sum += protocol
        }
        return checksum(pkt, offset, length, sum)
    }

    fun checksum(b: ByteArray, offset: Int, length: Int, initial: Long): Int {
        var sum = initial + sumWords(b, offset, length)
        while (sum ushr 16 != 0L) sum = (sum and 0xffff) + (sum ushr 16)
        return (sum.inv() and 0xffff).toInt()
    }

    private fun sumWords(b: ByteArray, offset: Int, length: Int): Long {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += b.u16(i)
            i += 2
        }
        if (i < end) sum += b[i].u8() shl 8
        return sum
    }
}

internal fun Byte.u8(): Int = toInt() and 0xff
internal fun ByteArray.u16(i: Int): Int = (this[i].u8() shl 8) or this[i + 1].u8()
internal fun ByteArray.u32(i: Int): Long = (u16(i).toLong() shl 16) or u16(i + 2).toLong()
internal fun ByteArray.put16(i: Int, v: Int) {
    this[i] = (v ushr 8).toByte()
    this[i + 1] = v.toByte()
}
internal fun ByteArray.put32(i: Int, v: Long) {
    put16(i, (v ushr 16).toInt() and 0xffff)
    put16(i + 2, v.toInt() and 0xffff)
}
