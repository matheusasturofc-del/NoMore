package com.nomore.app.core

/** Reconhece as telas do sistema que serviriam para remover o NoMore sem a senha. */
class GuardPolicy(private val appName: String, markers: List<String>) {
    private val markers = markers.map(::normalize)

    /**
     * @param texts textos visíveis na janela, um por elemento
     * @param vpnRunning se a nossa VPN está ligada; desligada, o diálogo do sistema é o nosso pedido de permissão
     */
    fun shouldBlock(packageName: String, texts: List<String>, vpnRunning: Boolean): Boolean {
        if (packageName == VPN_DIALOGS) return vpnRunning
        val screen = texts.map(::normalize)
        // As nossas descrições só aparecem nas telas que desligam a acessibilidade e o administrador.
        if (screen.any { text -> markers.any { it in text } }) return true
        if (screen.none { appName.lowercase() in it }) return false
        if ("packageinstaller" in packageName) return screen.any { UNINSTALL.containsMatchIn(it) }
        return screen.any { DANGEROUS.matches(it) }
    }

    private fun normalize(text: String) = text.replace(SPACES, " ").trim().lowercase()

    private companion object {
        const val VPN_DIALOGS = "com.android.vpndialogs"
        val SPACES = Regex("""\s+""")
        val UNINSTALL = Regex("desinstal|uninstall")

        /** Botões e opções em português, inglês e espanhol. */
        val DANGEROUS = Regex(
            "desinstalar.*|uninstall.*|" +
                "forçar (a )?(parada|interrupção)|force[ -]stop|forzar (la )?detención|" +
                "desativar|disable|deactivate|desactivar|desligar|turn off|" +
                "(desativar|deactivate|desactivar) (este|esta|esse|o|this) .*|" +
                "limpar (os )?dados|(clear|delete) (all )?(data|storage)|borrar (los )?datos|" +
                "(desconectar|disconnect)( .*)?|" +
                "esquecer( vpn)?|forget( vpn)?|olvidar( vpn)?|" +
                "vpn sempre ativa|always-on vpn|vpn siempre activa(da)?|" +
                "(usar|use) (o )?(serviço|service|servicio|nomore)",
        )
    }
}
