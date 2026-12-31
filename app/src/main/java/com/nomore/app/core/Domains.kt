package com.nomore.app.core

import java.net.IDN

object Domains {
    /** Aceita "https://www.Exemplo.com/pagina", "exemplo.com." etc. Devolve null se não for um domínio. */
    fun normalize(input: String): String? {
        val host = input.trim()
            .substringAfter("://")
            .substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':')
            .trim('.').removePrefix("*.")
        if (host.isEmpty()) return null
        val ascii = runCatching { IDN.toASCII(host) }.getOrNull()?.lowercase() ?: return null
        return ascii.takeIf { isValid(it) }
    }

    /** Lê uma linha nos formatos "0.0.0.0 dominio", "*.dominio" ou "dominio". */
    fun parseListLine(line: String): String? {
        val text = line.substringBefore('#').trim()
        if (text.isEmpty() || text[0] == '!') return null
        val host = text.substringAfterLast(' ').substringAfterLast('\t').removePrefix("*.").lowercase()
        return host.takeIf { isValid(it) }
    }

    /** Sem expressão regular: roda para milhões de linhas a cada atualização das listas. */
    private fun isValid(host: String): Boolean {
        if (host.length > 253) return false
        var labelStart = 0
        var letters = false
        for (i in host.indices) {
            when (host[i]) {
                '.' -> {
                    if (i - labelStart !in 1..63) return false
                    labelStart = i + 1
                    letters = false
                }
                in 'a'..'z' -> letters = true
                in '0'..'9', '-', '_' -> Unit
                else -> return false
            }
        }
        // O último trecho precisa ter letras; senão seria um endereço IP.
        return labelStart > 0 && letters && host.length - labelStart <= 63
    }

    /** "a.b.com" -> "a.b.com", "b.com", "com" */
    fun suffixes(host: String): Sequence<String> =
        generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }
}
