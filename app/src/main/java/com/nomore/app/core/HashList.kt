package com.nomore.app.core

import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.LongBuffer

/**
 * Conjunto de domínios guardado como hashes de 64 bits ordenados, consultado por busca binária
 * direto do arquivo mapeado em memória (mais de um milhão de domínios quase sem usar RAM).
 *
 * Formato (big-endian): "NMBL", versão (int), data de criação em ms (long), quantidade (int), hashes.
 * tools/build_blocklist.py gera o mesmo formato.
 */
class HashList private constructor(private val hashes: LongBuffer, val createdAt: Long) {
    val size: Int get() = hashes.limit()

    private operator fun contains(hash: Long): Boolean {
        var low = 0
        var high = hashes.limit() - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val value = hashes.get(mid)
            when {
                value < hash -> low = mid + 1
                value > hash -> high = mid - 1
                else -> return true
            }
        }
        return false
    }

    /** Verdadeiro se o domínio ou qualquer domínio pai estiver na lista. */
    fun matches(host: String): Boolean {
        // O hash é calculado de trás para a frente, então uma passada só cobre todos os pais.
        var hash = SEED
        for (i in host.indices.reversed()) {
            if (host[i] == '.' && hash in this) return true
            hash = step(hash, host[i])
        }
        return hash in this
    }

    fun toLongArray() = LongArray(size) { hashes.get(it) }

    companion object {
        private const val MAGIC = 0x4E4D424C // "NMBL"
        private const val VERSION = 1
        private const val HEADER = 20
        private const val SEED = -0x340d631b7bdddcdbL // FNV-1a 64
        private const val PRIME = 0x100000001b3L

        private fun step(hash: Long, c: Char) = (hash xor (c.code.toLong() and 0xff)) * PRIME

        fun hash(host: String): Long {
            var hash = SEED
            for (i in host.indices.reversed()) hash = step(hash, host[i])
            return hash
        }

        fun read(buffer: ByteBuffer): HashList {
            val data = buffer.duplicate()
            require(data.remaining() >= HEADER && data.getInt() == MAGIC && data.getInt() == VERSION) {
                "Lista em formato desconhecido"
            }
            val createdAt = data.getLong()
            val count = data.getInt()
            require(count >= 0 && data.remaining().toLong() == count * 8L) { "Lista incompleta" }
            return HashList(data.slice().asLongBuffer(), createdAt)
        }

        /** Grava os [count] primeiros valores de [hashes], ordenando e removendo repetidos. */
        fun write(file: File, hashes: LongArray, count: Int, createdAt: Long): Int {
            hashes.sort(0, count)
            var unique = 0
            for (i in 0 until count) {
                if (unique == 0 || hashes[i] != hashes[unique - 1]) hashes[unique++] = hashes[i]
            }
            DataOutputStream(file.outputStream().buffered(1 shl 16)).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeLong(createdAt)
                out.writeInt(unique)
                for (i in 0 until unique) out.writeLong(hashes[i])
            }
            return unique
        }
    }
}
