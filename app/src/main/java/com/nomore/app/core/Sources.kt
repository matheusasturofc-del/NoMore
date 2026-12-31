package com.nomore.app.core

/** Listas públicas usadas no app e em tools/build_blocklist.py. */
object Sources {
    val URLS = listOf(
        // Pornografia, hentai e boa parte dos sites de gore
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts",
        "https://raw.githubusercontent.com/sjhgvr/oisd/main/domainswild2_nsfw.txt",
        "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/nsfw-onlydomains.txt",
        "https://raw.githubusercontent.com/blocklistproject/Lists/master/porn.txt",
        "https://raw.githubusercontent.com/Sinfonietta/hostfiles/master/pornography-hosts",
        "https://raw.githubusercontent.com/ShadowWhisperer/BlockLists/master/RAW/Adult",
        // Gore e conteúdo chocante
        "https://raw.githubusercontent.com/ShadowWhisperer/BlockLists/master/RAW/Shock",
        // Servidores de DNS criptografado, que serviriam para contornar o bloqueio
        "https://raw.githubusercontent.com/dibdot/DoH-IP-blocklists/master/doh-domains.txt",
    )
}
