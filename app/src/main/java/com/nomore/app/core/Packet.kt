package com.nomore.app.core

/** Pacote IPv4/IPv6 com UDP ou TCP recebido da interface da VPN. */
class Packet private constructor(
    private val data: ByteArray,
    private val length: Int,
    private val v6: Boolean,
    private val l4: Int,
    val protocol: Int,
) {
    val destinationPort: Int get() = u16(l4 + 2)
    val payload: ByteArray get() = data.copyOfRange(l4 + UDP_HEADER, minOf(length, l4 + maxOf(u16(l4 + 4), UDP_HEADER)))

    /** Monta a resposta UDP, com origem e destino trocados. */
    fun udpReply(payload: ByteArray): ByteArray {
        val size = UDP_HEADER + payload.size
        val out = ipReply(UDP, size)
        val at = out.size - size
        copyPorts(out, at)
        put16(out, at + 4, size)
        payload.copyInto(out, at + UDP_HEADER)
        val sum = l4Checksum(out, at, UDP)
        put16(out, at + 6, if (sum == 0) 0xffff else sum)
        return out
    }

    /** RST para a conexão TCP falhar na hora em vez de esperar o tempo limite. Null se não couber. */
    fun tcpReset(): ByteArray? {
        val flags = data[l4 + 13].toInt()
        if (flags and RST != 0) return null
        val out = ipReply(TCP, TCP_HEADER)
        val at = out.size - TCP_HEADER
        copyPorts(out, at)
        if (flags and ACK != 0) {
            data.copyInto(out, at + 4, l4 + 8, l4 + 12)
            out[at + 13] = RST.toByte()
        } else {
            val header = ((data[l4 + 12].toInt() and 0xf0) shr 4) * 4
            val used = (length - l4 - header).coerceAtLeast(0) + (flags and SYN shr 1) + (flags and FIN)
            put32(out, at + 8, u32(l4 + 4) + used)
            out[at + 13] = (RST or ACK).toByte()
        }
        out[at + 12] = 0x50
        put16(out, at + 16, l4Checksum(out, at, TCP))
        return out
    }

    private fun copyPorts(out: ByteArray, at: Int) {
        data.copyInto(out, at, l4 + 2, l4 + 4)
        data.copyInto(out, at + 2, l4, l4 + 2)
    }

    private fun ipReply(protocol: Int, l4Size: Int): ByteArray {
        val out: ByteArray
        if (v6) {
            out = ByteArray(V6_HEADER + l4Size)
            out[0] = 0x60
            put16(out, 4, l4Size)
            out[6] = protocol.toByte()
            out[7] = 64
            data.copyInto(out, 8, 24, 40)
            data.copyInto(out, 24, 8, 24)
        } else {
            out = ByteArray(V4_HEADER + l4Size)
            out[0] = 0x45
            put16(out, 2, out.size)
            out[8] = 64
            out[9] = protocol.toByte()
            data.copyInto(out, 12, 16, 20)
            data.copyInto(out, 16, 12, 16)
            put16(out, 10, fold(sum(out, 0, V4_HEADER)))
        }
        return out
    }

    private fun l4Checksum(out: ByteArray, at: Int, protocol: Int): Int {
        val addresses = if (v6) 8 to V6_HEADER else 12 to V4_HEADER
        val pseudo = sum(out, addresses.first, addresses.second) + protocol + (out.size - at)
        return fold(pseudo + sum(out, at, out.size))
    }

    private fun u16(at: Int) = ((data[at].toInt() and 0xff) shl 8) or (data[at + 1].toInt() and 0xff)
    private fun u32(at: Int) = (u16(at) shl 16) or u16(at + 2)

    companion object {
        const val TCP = 6
        const val UDP = 17
        private const val V4_HEADER = 20
        private const val V6_HEADER = 40
        private const val UDP_HEADER = 8
        private const val TCP_HEADER = 20
        private const val FIN = 0x01
        private const val SYN = 0x02
        private const val RST = 0x04
        private const val ACK = 0x10

        fun parse(data: ByteArray, length: Int): Packet? {
            if (length < V4_HEADER) return null
            val v6 = when (data[0].toInt() and 0xf0 shr 4) {
                4 -> false
                6 -> true
                else -> return null
            }
            val l4: Int
            val protocol: Int
            if (v6) {
                if (length < V6_HEADER) return null
                l4 = V6_HEADER
                protocol = data[6].toInt() and 0xff
            } else {
                // Fragmentos não carregam uma consulta completa.
                if (data[6].toInt() and 0x3f != 0 || data[7].toInt() != 0) return null
                l4 = (data[0].toInt() and 0x0f) * 4
                if (l4 < V4_HEADER) return null
                protocol = data[9].toInt() and 0xff
            }
            val minimum = when (protocol) {
                TCP -> TCP_HEADER
                UDP -> UDP_HEADER
                else -> return null
            }
            if (length < l4 + minimum) return null
            return Packet(data, length, v6, l4, protocol)
        }

        private fun put16(out: ByteArray, at: Int, value: Int) {
            out[at] = (value shr 8).toByte()
            out[at + 1] = value.toByte()
        }

        private fun put32(out: ByteArray, at: Int, value: Int) {
            put16(out, at, value ushr 16)
            put16(out, at + 2, value)
        }

        internal fun sum(b: ByteArray, from: Int, to: Int): Long {
            var total = 0L
            var i = from
            while (i < to) {
                total += ((b[i].toInt() and 0xff) shl 8) or (if (i + 1 < to) b[i + 1].toInt() and 0xff else 0)
                i += 2
            }
            return total
        }

        internal fun fold(value: Long): Int {
            var total = value
            while (total shr 16 != 0L) total = (total and 0xffff) + (total shr 16)
            return total.toInt().inv() and 0xffff
        }
    }
}
