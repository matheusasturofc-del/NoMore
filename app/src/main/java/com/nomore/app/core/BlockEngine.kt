package com.nomore.app.core

/** Decide se um domínio é bloqueado. */
class BlockEngine(
    private val list: HashList?,
    private val userBlocked: Set<String> = emptySet(),
    private val userAllowed: Set<String> = emptySet(),
) {
    fun isBlocked(rawHost: String): Boolean {
        val host = rawHost.lowercase().trimEnd('.')
        if (host.isEmpty()) return false
        val suffixes = Domains.suffixes(host).toList()

        if (suffixes.any { it in userBlocked }) return true
        // O Firefox só desliga o DNS criptografado próprio se este domínio não existir.
        if (host == "use-application-dns.net") return true
        if (suffixes.any { it in userAllowed || it in SUPPORT_SITES }) return false
        // Evita que um erro numa lista de terceiros derrube serviços essenciais.
        if (host in ESSENTIAL || host.removePrefix("www.") in ESSENTIAL) return false
        if (suffixes.any { it in GORE_AND_HENTAI }) return true
        if (list?.matches(host) == true) return true
        if (suffixes.last() in ADULT_TLDS) return true
        return KEYWORDS.any { it in host }
    }

    private companion object {
        val ADULT_TLDS = setOf("xxx", "porn", "adult", "sex")

        /** Pega espelhos e sites novos que ainda não chegaram às listas. */
        val KEYWORDS = listOf("porn", "hentai", "xvideos", "xnxx", "xhamster", "redtube", "rule34")

        /** Complemento próprio: sites de gore e hentai ausentes das listas públicas. */
        val GORE_AND_HENTAI = setOf("hoodsite.com", "deathaddict.co", "effedupmovies.com", "privacy.com.br")

        /** Sites de apoio a quem quer parar; as listas e palavras-chave os bloqueariam por engano. */
        val SUPPORT_SITES = setOf(
            "nofap.com", "yourbrainonporn.com", "fightthenewdrug.org", "pornhelp.org",
            "easypeasymethod.org", "pornaddictsanonymous.org",
        )

        val ESSENTIAL = setOf(
            "google.com", "google.com.br", "googleapis.com", "gstatic.com", "youtube.com", "bing.com",
            "duckduckgo.com", "whatsapp.com", "whatsapp.net", "facebook.com", "instagram.com",
            "microsoft.com", "apple.com", "icloud.com", "amazon.com", "amazon.com.br", "cloudflare.com",
            "wikipedia.org", "github.com", "gov.br", "android.com", "raw.githubusercontent.com",
        )
    }
}
