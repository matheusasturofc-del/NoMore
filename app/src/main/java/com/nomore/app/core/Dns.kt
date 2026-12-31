package com.nomore.app.core

/** O mínimo do protocolo DNS: ler a pergunta e montar respostas curtas. */
object Dns {
    const val NXDOMAIN = 3
    const val SERVFAIL = 2
    private const val HEADER = 12

    /** Nome consultado, ou null se a mensagem não for uma consulta comum com uma pergunta. */
    fun questionName(message: ByteArray): String? {
        if (message.size < HEADER + 5 || message[2].toInt() and 0x80 != 0) return null
        if (u16(message, 4) != 1) return null
        val name = StringBuilder()
        var pos = HEADER
        while (true) {
            val length = message.getOrNull(pos)?.toInt()?.and(0xff) ?: return null
            if (length == 0) break
            if (length > 63 || pos + 1 + length >= message.size) return null
            if (name.isNotEmpty()) name.append('.')
            for (i in pos + 1..pos + length) name.append((message[i].toInt() and 0xff).toChar())
            pos += length + 1
        }
        if (pos + 5 > message.size) return null
        return name.toString().lowercase()
    }

    /** Resposta sem registros para [query], que já deve ter passado por [questionName]. */
    fun emptyReply(query: ByteArray, code: Int): ByteArray {
        var end = HEADER
        while (query[end].toInt() != 0) end += (query[end].toInt() and 0xff) + 1
        val reply = query.copyOf(end + 5)
        reply[2] = (0x80 or (query[2].toInt() and 0x01)).toByte() // resposta, mantendo RD
        reply[3] = (0x80 or code).toByte() // recursão disponível
        for (i in 6..11) reply[i] = 0
        return reply
    }

    fun isReplyTo(query: ByteArray, reply: ByteArray, length: Int): Boolean =
        length >= HEADER && reply[0] == query[0] && reply[1] == query[1] && reply[2].toInt() and 0x80 != 0

    fun isTruncated(reply: ByteArray): Boolean = reply[2].toInt() and 0x02 != 0

    private fun u16(b: ByteArray, at: Int) = ((b[at].toInt() and 0xff) shl 8) or (b[at + 1].toInt() and 0xff)
}
