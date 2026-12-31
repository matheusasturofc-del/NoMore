package com.nomore.app

import android.content.Context
import android.net.ConnectivityManager
import com.nomore.app.core.Dns
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Encaminha consultas permitidas. Usa o DNS familiar da Cloudflare, que também filtra conteúdo adulto,
 * e recorre ao DNS da própria rede quando ele não responde (Wi-Fi de hotel, redes corporativas).
 *
 * O NoMore fica fora da própria VPN, então estes sockets saem direto pela rede real.
 */
class DnsForwarder(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    @Volatile
    private var familyDnsDownUntil = 0L

    fun resolve(query: ByteArray, host: String): ByteArray? {
        val network = networkServers()
        val local = '.' !in host || LOCAL_SUFFIXES.any(host::endsWith)
        val servers = when {
            local -> network
            System.currentTimeMillis() < familyDnsDownUntil -> network + FAMILY
            else -> FAMILY + network
        }
        for (server in servers) {
            val reply = try {
                ask(server, query)
            } catch (_: IOException) {
                if (server == FAMILY.last()) familyDnsDownUntil = System.currentTimeMillis() + 60_000
                continue
            }
            return reply
        }
        return null
    }

    private fun networkServers(): List<InetAddress> =
        connectivity.getLinkProperties(connectivity.activeNetwork)?.dnsServers.orEmpty()

    private fun ask(server: InetAddress, query: ByteArray): ByteArray {
        DatagramSocket().use { socket ->
            socket.soTimeout = 1500
            socket.connect(server, 53)
            socket.send(DatagramPacket(query, query.size))
            val packet = DatagramPacket(ByteArray(4096), 4096)
            do socket.receive(packet) while (!Dns.isReplyTo(query, packet.data, packet.length))
            if (!Dns.isTruncated(packet.data)) return packet.data.copyOf(packet.length)
        }
        return askTcp(server, query)
    }

    /** A VPN só atende UDP, então respostas grandes são buscadas por TCP aqui e entregues inteiras. */
    private fun askTcp(server: InetAddress, query: ByteArray): ByteArray = Socket().use { socket ->
        socket.connect(InetSocketAddress(server, 53), 1500)
        socket.soTimeout = 1500
        DataOutputStream(socket.getOutputStream().buffered()).apply {
            writeShort(query.size)
            write(query)
            flush()
        }
        val input = DataInputStream(socket.getInputStream())
        ByteArray(input.readUnsignedShort()).also(input::readFully)
    }

    private companion object {
        val FAMILY: List<InetAddress> = listOf("1.1.1.3", "1.0.0.3").map(InetAddress::getByName)
        val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa")
    }
}
