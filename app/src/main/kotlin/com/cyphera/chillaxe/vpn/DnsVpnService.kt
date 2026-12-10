package com.cyphera.chillaxe.vpn

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import com.cyphera.chillaxe.device.DevicePolicy
import com.cyphera.chillaxe.dns.DnsPacketHandler
import com.cyphera.chillaxe.dns.DohDomains
import com.cyphera.chillaxe.dns.TunnelAction
import com.cyphera.chillaxe.dns.Verdict
import com.cyphera.chillaxe.graph
import com.cyphera.chillaxe.policy.DayClock
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.time.ZoneId
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The site filter: a VPN that only captures DNS.
 *
 * The tunnel gets a private resolver address (10.111.222.1) and routes only that
 * address and the public DoH resolver IPs. All other traffic goes straight out, so
 * speed, battery and calls are unaffected. Blocked names get 0.0.0.0 / ::, allowed
 * queries are forwarded to 1.1.1.1 (then 8.8.8.8) over sockets that bypass the tunnel.
 * Nothing about a query is logged; only a daily count of blocked requests is kept.
 *
 * It runs as the always-on VPN, set by the device owner, so the system starts it at
 * boot and restarts it if it dies, and DISALLOW_CONFIG_VPN stops it being switched off.
 */
class DnsVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null
    private var reader: Thread? = null
    private var pool: ExecutorService? = null
    private var flusher: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        start()
        return START_STICKY
    }

    @Synchronized
    private fun start() {
        if (tun != null) return
        val fd = try {
            Builder()
                .setSession("Chillaxe site filter")
                .setMtu(MTU)
                .setBlocking(true)
                .setMetered(false)
                .addAddress(TUN_V4, 32)
                .addDnsServer(DNS_V4)
                .addRoute(DNS_V4, 32)
                .addAddress(TUN_V6, 128)
                .apply {
                    DohDomains.IPV4.forEach { addRoute(it, 32) }
                    DohDomains.IPV6.forEach { addRoute(it, 128) }
                    // Chillaxe's own upstream sockets are also protect()ed; this is belt and braces.
                    try {
                        addDisallowedApplication(packageName)
                    } catch (_: Exception) {
                    }
                }
                .establish()
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "VPN establish failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
        if (fd == null) {
            // Not authorised yet, or another failure: show the notice, never run unfiltered silently.
            SiteFilter.markDown()
            stopSelf()
            return
        }
        tun = fd
        val workers = Executors.newFixedThreadPool(WORKERS)
        pool = workers
        val upstream = Upstream(this)
        val handler = DnsPacketHandler({ SiteFilter.matcher }) { v ->
            if (v == Verdict.BLOCK_SITE) SiteFilter.pendingBlocked.incrementAndGet()
        }
        val output = FileOutputStream(fd.fileDescriptor)
        reader = Thread({ readLoop(fd, handler, upstream, workers, output) }, "chillaxe-dns").apply { start() }
        flusher = graph.scope.launch {
            while (isActive) {
                delay(60_000L)
                flushBlocked()
            }
        }
        SiteFilter.markUp()
        Log.i(DevicePolicy.TAG, "site filter up")
    }

    private fun readLoop(
        fd: ParcelFileDescriptor,
        handler: DnsPacketHandler,
        upstream: Upstream,
        workers: ExecutorService,
        output: FileOutputStream,
    ) {
        val input = FileInputStream(fd.fileDescriptor)
        val buf = ByteArray(MTU)
        try {
            while (!Thread.currentThread().isInterrupted) {
                val n = input.read(buf)
                if (n <= 0) {
                    if (n < 0) break else continue
                }
                when (val a = handler.handle(buf, n)) {
                    TunnelAction.Drop -> Unit
                    is TunnelAction.Reply -> write(output, a.packet)
                    is TunnelAction.Forward -> try {
                        workers.execute {
                            val answer = upstream.resolve(a.pending.message)
                            write(output, handler.replyFor(a.pending, answer))
                        }
                    } catch (_: RejectedExecutionException) {
                        // Shutting down.
                    }
                }
            }
        } catch (e: IOException) {
            Log.i(DevicePolicy.TAG, "tunnel closed: ${e.message}")
        } catch (e: Exception) {
            Log.w(DevicePolicy.TAG, "tunnel loop failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun write(output: FileOutputStream, packet: ByteArray) {
        try {
            synchronized(output) { output.write(packet) }
        } catch (_: IOException) {
            // The tunnel is closing; the client will retry.
        }
    }

    private fun flushBlocked() {
        val n = SiteFilter.pendingBlocked.getAndSet(0)
        if (n == 0L) return
        val day = DayClock.dayKey(System.currentTimeMillis(), ZoneId.systemDefault())
        graph.scope.launch { graph.settings.addBlocked(day, n) }
    }

    @Synchronized
    private fun stop() {
        flusher?.cancel()
        flusher = null
        flushBlocked()
        reader?.interrupt()
        reader = null
        pool?.shutdownNow()
        pool = null
        try {
            tun?.close()
        } catch (_: IOException) {
        }
        tun = null
        SiteFilter.markDown()
    }

    override fun onRevoke() {
        Log.w(DevicePolicy.TAG, "site filter revoked")
        stop()
        super.onRevoke()
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    companion object {
        const val TUN_V4 = "10.111.222.2"
        const val DNS_V4 = "10.111.222.1"
        const val TUN_V6 = "fd00:111:222::2"
        const val MTU = 16384
        private const val WORKERS = 4

        /** Called by Exit after the always-on VPN has been cleared. */
        fun stopRunning() = SiteFilter.markDown()
    }
}
