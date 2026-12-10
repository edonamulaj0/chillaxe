package com.cyphera.chillaxe.vpn

import android.net.VpnService
import android.util.Log
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.dns.DnsMessage
import com.cyphera.chillaxe.dns.DnsPacketHandler
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Forwards an allowed DNS query to the upstream resolver. This is the only network
 * code in Chillaxe. Sockets are protect()ed so they leave through the real network,
 * not the tunnel. Large answers that come back truncated are fetched again over TCP.
 */
class Upstream(private val vpn: VpnService) {

    fun resolve(query: ByteArray): ByteArray? {
        for (server in SERVERS) {
            val answer = udp(server, query) ?: continue
            if (DnsMessage.isTruncated(answer, answer.size)) {
                tcp(server, query)?.let { if (it.size <= DnsPacketHandler.MAX_UDP_REPLY) return it }
            }
            return answer
        }
        return null
    }

    private fun udp(server: InetAddress, query: ByteArray): ByteArray? = try {
        DatagramSocket().use { s ->
            if (!vpn.protect(s)) return null
            s.soTimeout = TIMEOUT_MS
            s.send(DatagramPacket(query, query.size, server, 53))
            val buf = ByteArray(DnsPacketHandler.MAX_UDP_REPLY)
            val p = DatagramPacket(buf, buf.size)
            s.receive(p)
            buf.copyOf(p.length)
        }
    } catch (e: Exception) {
        Log.d(DevicePolicy.TAG, "upstream udp ${server.hostAddress}: ${e.javaClass.simpleName}")
        null
    }

    private fun tcp(server: InetAddress, query: ByteArray): ByteArray? = try {
        Socket().use { s ->
            if (!vpn.protect(s)) return null
            s.soTimeout = TIMEOUT_MS
            s.connect(InetSocketAddress(server, 53), TIMEOUT_MS)
            val out = DataOutputStream(s.getOutputStream())
            out.writeShort(query.size)
            out.write(query)
            out.flush()
            val input = DataInputStream(s.getInputStream())
            val len = input.readUnsignedShort()
            ByteArray(len).also { input.readFully(it) }
        }
    } catch (e: Exception) {
        Log.d(DevicePolicy.TAG, "upstream tcp ${server.hostAddress}: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        private const val TIMEOUT_MS = 2_500

        /** 1.1.1.1 first, 8.8.8.8 as fallback. IP literals: no lookup needed. */
        private val SERVERS: List<InetAddress> = listOf(
            InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
            InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)),
        )
    }
}
