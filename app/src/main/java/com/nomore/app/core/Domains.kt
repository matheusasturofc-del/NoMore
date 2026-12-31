package com.nomore.app.core

import java.net.IDN

object Domains {
    private val VALID = Regex("""([a-z0-9_-]{1,63}\.)+[a-z0-9-]*[a-z][a-z0-9-]*""")

    /** Aceita "https://www.Exemplo.com/pagina", "exemplo.com." etc. Devolve null se não for um domínio. */
    fun normalize(input: String): String? {
        val host = input.trim()
            .substringAfter("://")
            .substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':')
            .trim('.').removePrefix("*.")
        if (host.isEmpty()) return null
        val ascii = runCatching { IDN.toASCII(host) }.getOrNull()?.lowercase() ?: return null
        return ascii.takeIf { it.length <= 253 && VALID.matches(it) }
    }

    /** Lê uma linha nos formatos "0.0.0.0 dominio", "*.dominio" ou "dominio". */
    fun parseListLine(line: String): String? {
        val text = line.substringBefore('#').trim()
        if (text.isEmpty() || text[0] == '!') return null
        val host = text.substringAfterLast(' ').substringAfterLast('\t').removePrefix("*.").lowercase()
        return host.takeIf { it.length <= 253 && VALID.matches(it) }
    }

    /** "a.b.com" -> "a.b.com", "b.com", "com" */
    fun suffixes(host: String): Sequence<String> =
        generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }
}
