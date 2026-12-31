package com.nomore.app

import android.content.Context
import android.util.Log
import com.nomore.app.core.BlockEngine
import com.nomore.app.core.Domains
import com.nomore.app.core.HashList
import com.nomore.app.core.Sources
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.FileChannel

/** Carrega a lista (a baixada ou a que vem no APK) e a mantém atualizada. */
object Blocklist {
    private const val TAG = "Blocklist"
    private const val MIN_DOMAINS = 200_000

    @Volatile
    private var list: HashList? = null

    @Volatile
    var engine = BlockEngine(null)
        private set

    val size: Int get() = list?.size ?: 0
    val updatedAt: Long get() = list?.createdAt ?: 0

    fun init(context: Context) {
        val bundled = context.assets.openFd("blocklist.bin").use { fd ->
            fd.createInputStream().channel.use {
                HashList.read(it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
            }
        }
        val downloaded = file(context).takeIf { it.exists() }?.let { file ->
            runCatching { open(file) }.onFailure { Log.w(TAG, "Lista baixada inválida", it) }.getOrNull()
        }
        // Uma versão nova do app pode trazer uma lista mais recente que a baixada.
        list = listOfNotNull(downloaded, bundled).maxBy { it.createdAt }
        rebuild()
    }

    fun rebuild() {
        engine = BlockEngine(list, Settings.userBlocked, Settings.userAllowed)
    }

    /** Baixa todas as fontes. Devolve false se nenhuma respondeu; nesse caso a lista atual continua valendo. */
    @Synchronized
    fun update(context: Context): Boolean {
        var hashes = LongArray(2_000_000)
        var count = 0
        fun add(hash: Long) {
            if (count == hashes.size) hashes = hashes.copyOf(count * 2)
            hashes[count++] = hash
        }

        var failed = 0
        for (url in Sources.URLS) {
            val before = count
            try {
                download(url) { line -> Domains.parseListLine(line)?.let { add(HashList.hash(it)) } }
                if (count == before) throw IOException("Resposta sem domínios")
            } catch (e: IOException) {
                Log.w(TAG, "Falha ao baixar $url", e)
                failed++
            }
        }
        if (failed == Sources.URLS.size) return false
        // Com alguma fonte fora do ar, mantém o que já era bloqueado em vez de encolher a lista.
        if (failed > 0 || count < MIN_DOMAINS) list?.toLongArray()?.forEach(::add)

        val target = file(context)
        val temporary = File(target.path + ".tmp")
        HashList.write(temporary, hashes, count, System.currentTimeMillis())
        if (!temporary.renameTo(target)) return false
        list = open(target)
        rebuild()
        return true
    }

    private fun download(url: String, onLine: (String) -> Unit) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.bufferedReader().useLines { it.forEach(onLine) }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(file: File) = file.inputStream().channel.use {
        HashList.read(it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()))
    }

    private fun file(context: Context) = File(context.filesDir, "blocklist.bin")
}
