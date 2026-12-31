package com.nomore.app

import com.nomore.app.core.*
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val bundled = HashList.read(ByteBuffer.wrap(File("src/main/assets/blocklist.bin").readBytes()))

    @Test fun `lista do APK bloqueia as tres categorias`() {
        val engine = BlockEngine(bundled)
        val sites = "pornhub.com www.xvideos.com m.xhamster.com onlyfans.com redtube.com " + // pornografia
            "nhentai.net hanime.tv e-hentai.org gelbooru.com hitomi.la rule34.xxx superhentais.com " + // hentai
            "theync.com kaotic.com goregrish.com documentingreality.com seegore.com watchpeopledie.tv " +
            "livegore.com hoodsite.com goatse.ru " + // gore
            "dns.google cloudflare-dns.com" // desvios
        sites.split(' ').forEach { assertTrue(it, engine.isBlocked(it)) }
    }

    @Test fun `lista do APK nao bloqueia sites comuns`() {
        val engine = BlockEngine(bundled)
        ("google.com www.google.com youtube.com web.whatsapp.com instagram.com wikipedia.org pt.wikipedia.org globo.com " +
            "uol.com.br gov.br www.caixa.gov.br itau.com.br nubank.com.br mercadolivre.com.br reddit.com x.com " +
            "netflix.com spotify.com github.com discord.com telegram.org crunchyroll.com myanimelist.net twitch.tv " +
            "essex.ac.uk nofap.com yourbrainonporn.com play.googleapis.com")
            .split(' ').forEach { assertFalse(it, engine.isBlocked(it)) }
    }

    @Test fun `regras do usuario e dominios parecidos`() {
        val engine = BlockEngine(bundled, userBlocked = setOf("reddit.com"), userAllowed = setOf("pornhub.com"))
        assertTrue(engine.isBlocked("old.reddit.com"))
        assertFalse(engine.isBlocked("notreddit.com"))
        assertFalse(engine.isBlocked("www.pornhub.com"))
        assertTrue(engine.isBlocked("PornHub.com.evil-hentai.net."))
        assertTrue(engine.isBlocked("qualquer.xxx"))
        assertTrue(engine.isBlocked("use-application-dns.net"))
    }

    @Test fun `gravar e ler a lista ordena e remove repetidos`() {
        val file = File.createTempFile("lista", ".bin")
        val hashes = longArrayOf(HashList.hash("b.com"), HashList.hash("a.com"), HashList.hash("b.com"), 99)
        assertEquals(2, HashList.write(file, hashes, 3, 7))
        val list = HashList.read(ByteBuffer.wrap(file.readBytes()))
        assertEquals(7, list.createdAt)
        assertTrue(list.matches("x.y.a.com") && list.matches("b.com"))
        assertFalse(list.matches("ab.com") || list.matches("com"))
        assertThrows(IllegalArgumentException::class.java) {
            HashList.read(ByteBuffer.wrap(file.readBytes().copyOf(25)))
        }
    }

    @Test fun `normaliza enderecos e linhas de lista`() {
        assertEquals("www.exemplo.com", Domains.normalize(" https://user@www.Exemplo.com:8080/a?b=c.d "))
        assertEquals("xn--caf-dma.com", Domains.normalize("café.com"))
        listOf("", "exemplo", "a b.com", "1.2.3.4", "..").forEach { assertNull(it, Domains.normalize(it)) }
        assertEquals("a.com", Domains.parseListLine("0.0.0.0 a.com # nota"))
        assertEquals("a.com", Domains.parseListLine("*.a.com"))
        assertEquals("dns.a.com", Domains.parseListLine("dns.a.com            # 1.2.3.4"))
        listOf("# x", "", "! x", "<html>", "127.0.0.1 localhost", "0.0.0.0 0.0.0.0").forEach {
            assertNull(it, Domains.parseListLine(it))
        }
    }

    private fun query(name: String) = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).run {
            writeShort(0x1234); writeShort(0x0100); writeShort(1); writeShort(0); writeShort(0); writeShort(0)
            name.split('.').forEach { writeByte(it.length); writeBytes(it) }
            writeByte(0); writeShort(1); writeShort(1)
        }
    }.toByteArray()

    @Test fun `dns le a pergunta e monta NXDOMAIN`() {
        val query = query("Www.Exemplo.com")
        assertEquals("www.exemplo.com", Dns.questionName(query))
        val reply = Dns.emptyReply(query + ByteArray(11), Dns.NXDOMAIN)
        assertEquals(query.size, reply.size)
        assertEquals(0x8183, ByteBuffer.wrap(reply).getShort(2).toInt() and 0xffff)
        assertTrue(Dns.isReplyTo(query, reply, reply.size))
        for (size in 0 until query.size) assertNull(Dns.questionName(query.copyOf(size)))
    }

    private fun packet(from: String, to: String, protocol: Int, l4: ByteArray): ByteArray {
        val src = InetAddress.getByName(from).address
        val dst = InetAddress.getByName(to).address
        val header = if (src.size == 4) {
            ByteBuffer.allocate(20).put(0x45).put(0).putShort((20 + l4.size).toShort()).putInt(0)
                .put(64).put(protocol.toByte()).putShort(0).put(src).put(dst)
        } else {
            ByteBuffer.allocate(40).putInt(0x60000000).putShort(l4.size.toShort()).put(protocol.toByte()).put(64)
                .put(src).put(dst)
        }
        return header.array() + l4
    }

    /** Soma o pacote inteiro com o pseudo-cabeçalho; um checksum correto resulta em zero. */
    private fun assertChecksums(p: ByteArray, protocol: Int) {
        val v4 = p[0].toInt() shr 4 == 4
        val at = if (v4) 20 else 40
        if (v4) assertEquals(0, Packet.fold(Packet.sum(p, 0, 20)))
        assertEquals(0, Packet.fold(Packet.sum(p, if (v4) 12 else 8, p.size) + protocol + p.size - at))
    }

    @Test fun `resposta udp em ipv4 e ipv6`() {
        val question = query("a.com")
        for ((from, to) in listOf("10.0.0.1" to "10.0.0.2", "fd00::1" to "fd00::2")) {
            val udp = ByteBuffer.allocate(8 + question.size).putShort(40000.toShort()).putShort(53)
                .putShort((8 + question.size).toShort()).putShort(0).put(question).array()
            val raw = packet(from, to, Packet.UDP, udp)
            val parsed = Packet.parse(raw, raw.size)!!
            assertEquals(53, parsed.destinationPort)
            assertArrayEquals(question, parsed.payload)
            for (size in listOf(5, 6, 3000)) {
                val reply = parsed.udpReply(ByteArray(size) { 7 })
                assertChecksums(reply, Packet.UDP)
                val back = Packet.parse(reply, reply.size)!!
                assertEquals(40000, back.destinationPort)
                assertEquals(size, back.payload.size)
            }
            for (size in 0 until raw.size - question.size) assertNull(Packet.parse(raw, size))
        }
    }

    @Test fun `rst responde ao syn`() {
        val syn = ByteBuffer.allocate(20).putShort(5000).putShort(853).putInt(41).putInt(0)
            .put(0x50).put(0x02).array()
        val raw = packet("10.0.0.1", "1.1.1.1", Packet.TCP, syn)
        val reply = Packet.parse(raw, raw.size)!!.tcpReset()!!
        assertChecksums(reply, Packet.TCP)
        val tcp = ByteBuffer.wrap(reply, 20, 20).slice()
        assertEquals(42, tcp.getInt(8))
        assertEquals(0x14, tcp.get(13).toInt())
        assertNull(Packet.parse(reply, reply.size)!!.tcpReset())
    }

    @Test fun `senha e espera entre tentativas`() {
        val stored = PasswordHash.create("s3nha-boa")
        assertTrue(PasswordHash.verify("s3nha-boa", stored))
        assertFalse(PasswordHash.verify("s3nha-bo", stored))
        assertNotEquals(stored, PasswordHash.create("s3nha-boa"))
        assertEquals(0, PasswordHash.lockoutMillis(4))
        assertEquals(30_000, PasswordHash.lockoutMillis(5))
        assertEquals(3_600_000, PasswordHash.lockoutMillis(5000))
    }

    @Test fun `vigilancia reconhece as telas perigosas`() {
        val policy = GuardPolicy("NoMore", listOf("Protege o NoMore: pede a senha"))
        val settings = "com.android.settings"
        fun blocks(pkg: String, vararg texts: String) = policy.shouldBlock(pkg, texts.toList(), vpnRunning = true)

        assertTrue(blocks(settings, "Informações do app", "NoMore", "Desinstalar", "Forçar parada"))
        assertTrue(blocks(settings, "NoMore", "FORCE STOP"))
        assertTrue(blocks(settings, "NoMore", "VPN sempre ativa", "Esquecer VPN"))
        assertTrue(blocks(settings, "NoMore", "Deactivate this device admin app"))
        assertTrue(blocks(settings, "NoMore", "Desativar este app para administração do dispositivo"))
        assertFalse(blocks(settings, "NoMore", "Activate this device admin app"))
        assertTrue(blocks(settings, "NoMore", "Disconnect this VPN?", "Cancel", "Disconnect"))
        assertFalse(blocks(settings, "VPN", "NoMore", "Conectado"))
        assertTrue(blocks(settings, "qualquer", "Protege o  NoMore:\npede a senha."))
        assertTrue(blocks("com.google.android.packageinstaller", "NoMore", "Deseja desinstalar este app?"))
        assertTrue(blocks("com.android.vpndialogs", "Desconectar"))

        assertFalse(policy.shouldBlock("com.android.vpndialogs", listOf("NoMore", "OK"), vpnRunning = false))
        assertFalse(blocks(settings, "WhatsApp", "Desinstalar", "Forçar parada"))
        assertFalse(blocks(settings, "Apps", "NoMore", "WhatsApp", "Desativados"))
        assertFalse(blocks("com.google.android.packageinstaller", "NoMore", "Deseja atualizar este app?"))
    }
}
