package com.nomore.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import com.nomore.app.core.Dns
import com.nomore.app.core.Packet
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * VPN local: só as consultas de DNS passam por aqui. O restante do tráfego segue direto pela rede,
 * sem ser lido nem enviado a servidor algum.
 */
class BlockerVpnService : VpnService() {
    /** Ponta de escrita de um pipe: fechá-la encerra a leitura do túnel, que então se fecha sozinho. */
    private var stopSignal: FileDescriptor? = null
    private var activeTunnel: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        createChannels(this)
        try {
            val notification = statusNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(STATUS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } else {
                startForeground(STATUS_ID, notification)
            }
        } catch (e: RuntimeException) {
            // Sem a permissão de VPN o Android 14+ recusa o serviço; o app pede a permissão de novo.
            Log.w(TAG, "Serviço em primeiro plano recusado", e)
            shutdown()
            return START_NOT_STICKY
        }
        if (stopSignal == null && !connect()) {
            shutdown()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun connect(): Boolean {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            .setConfigureIntent(openAppIntent(this))
            .addAddress("10.111.222.1", 30)
            .addAddress("fd6e:6d6f:7265::1", 126)
            .addDnsServer(DNS_V4)
            .addDnsServer(DNS_V6)
            .addRoute(DNS_V4, 32)
            .addRoute(DNS_V6, 128)
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
            .addDisallowedApplication(packageName)
        PUBLIC_DNS_V4.forEach { builder.addRoute(it, 32) }
        PUBLIC_DNS_V6.forEach { builder.addRoute(it, 128) }
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        val descriptor = try {
            builder.establish()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Não foi possível abrir a VPN", e)
            null
        } ?: return false
        val (stopReader, stopWriter) = Os.pipe()
        stopSignal = stopWriter
        activeTunnel = descriptor
        if (Build.VERSION.SDK_INT >= 29) lockdown = isLockdownEnabled
        mutableRunning.value = true
        getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
        Thread({ readPackets(descriptor, stopReader) }, "vpn-dns").start()
        return true
    }

    private fun readPackets(descriptor: ParcelFileDescriptor, stop: FileDescriptor) {
        val workers = ThreadPoolExecutor(2, 64, 30, TimeUnit.SECONDS, SynchronousQueue())
        val input = FileInputStream(descriptor.fileDescriptor)
        val output = FileOutputStream(descriptor.fileDescriptor)
        val forwarder = DnsForwarder(this)

        fun send(packet: ByteArray) = try {
            synchronized(output) { output.write(packet) }
        } catch (e: IOException) {
            Log.d(TAG, "Resposta descartada", e)
        }

        val buffer = ByteArray(MTU)
        val tunnelPoll = StructPollfd().apply { fd = descriptor.fileDescriptor; events = OsConstants.POLLIN.toShort() }
        val stopPoll = StructPollfd().apply { fd = stop; events = OsConstants.POLLIN.toShort() }
        try {
            while (true) {
                Os.poll(arrayOf(tunnelPoll, stopPoll), -1)
                if (stopPoll.revents.toInt() != 0) break
                val length = input.read(buffer)
                if (length < 0) break
                if (length == 0) continue
                val packet = Packet.parse(buffer.copyOf(length), length) ?: continue
                if (packet.protocol == Packet.TCP) {
                    // Só chega aqui DNS criptografado ou por TCP, que serviria para contornar o bloqueio.
                    packet.tcpReset()?.let(::send)
                } else if (packet.destinationPort == 53) {
                    val query = packet.payload
                    val host = Dns.questionName(query) ?: continue
                    if (Blocklist.engine.isBlocked(host)) {
                        Settings.blockedCount++
                        send(packet.udpReply(Dns.emptyReply(query, Dns.NXDOMAIN)))
                        continue
                    }
                    try {
                        workers.execute {
                            val reply = forwarder.resolve(query, host) ?: Dns.emptyReply(query, Dns.SERVFAIL)
                            send(packet.udpReply(reply))
                        }
                    } catch (_: RejectedExecutionException) {
                        // Sobrecarga momentânea: o sistema repete a consulta.
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Túnel interrompido", e)
        } catch (e: ErrnoException) {
            Log.w(TAG, "Túnel interrompido", e)
        } finally {
            workers.shutdownNow()
            closeQuietly { descriptor.close() }
            closeQuietly { Os.close(stop) }
            // Se a leitura acabou sozinha, o serviço precisa saber para poder religar.
            Handler(Looper.getMainLooper()).post { if (activeTunnel === descriptor) shutdown() }
        }
    }

    /** Outra VPN assumiu ou o usuário desligou a nossa nas configurações. */
    override fun onRevoke() {
        shutdown()
        if (Settings.armed) notifyInactive(this)
    }

    override fun onDestroy() {
        closeTunnel()
        super.onDestroy()
    }

    private fun shutdown() {
        closeTunnel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun closeTunnel() {
        mutableRunning.value = false
        activeTunnel = null
        stopSignal?.let { closeQuietly { Os.close(it) } }
        stopSignal = null
    }

    private fun closeQuietly(close: () -> Unit) {
        try {
            close()
        } catch (e: IOException) {
            Log.w(TAG, "Erro ao fechar", e)
        } catch (e: ErrnoException) {
            Log.w(TAG, "Erro ao fechar", e)
        }
    }

    private fun statusNotification(): Notification = Notification.Builder(this, CHANNEL_STATUS)
        .setSmallIcon(R.drawable.ic_shield)
        .setContentTitle("Proteção ativa")
        .setContentText("Sites adultos e de gore estão bloqueados")
        .setContentIntent(openAppIntent(this))
        .setOngoing(true)
        .build()

    companion object {
        private const val TAG = "BlockerVpn"
        private const val ACTION_STOP = "com.nomore.app.STOP"
        private const val MTU = 16384
        private const val DNS_V4 = "10.111.222.2"
        private const val DNS_V6 = "fd6e:6d6f:7265::2"
        private const val CHANNEL_STATUS = "status"
        private const val CHANNEL_ALERT = "alert"
        private const val STATUS_ID = 1
        private const val ALERT_ID = 2

        /** Resolvedores públicos sem filtro, roteados para cá para não servirem de atalho. */
        private val PUBLIC_DNS_V4 = listOf(
            "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9", "149.112.112.112",
            "208.67.222.222", "208.67.220.220", "94.140.14.14", "94.140.15.15",
        )
        private val PUBLIC_DNS_V6 = listOf(
            "2606:4700:4700::1111", "2606:4700:4700::1001", "2001:4860:4860::8888", "2001:4860:4860::8844",
            "2620:fe::fe", "2620:fe::9",
        )

        private val mutableRunning = MutableStateFlow(false)
        val running: StateFlow<Boolean> = mutableRunning.asStateFlow()

        /** "Bloquear conexões sem VPN" impediria todo o tráfego que não passa por esta VPN. */
        @Volatile
        var lockdown = false
            private set

        /** Liga a VPN se a permissão já foi dada. Devolve false se o usuário ainda precisa autorizar. */
        fun start(context: Context): Boolean {
            if (running.value) return true
            if (prepare(context) != null) return false
            return try {
                context.startForegroundService(Intent(context, BlockerVpnService::class.java))
                true
            } catch (e: IllegalStateException) {
                Log.w(TAG, "O sistema não deixou iniciar em segundo plano", e)
                false
            }
        }

        fun stop(context: Context) {
            if (running.value) {
                context.startService(Intent(context, BlockerVpnService::class.java).setAction(ACTION_STOP))
            }
        }

        fun notifyInactive(context: Context) {
            createChannels(context)
            val notification = Notification.Builder(context, CHANNEL_ALERT)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle("Proteção desligada")
                .setContentText("Toque para ligar o bloqueio de novo")
                .setContentIntent(openAppIntent(context))
                .setAutoCancel(true)
                .build()
            context.getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
        }

        private fun createChannels(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL_STATUS, "Status da proteção", NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(CHANNEL_ALERT, "Proteção desligada", NotificationManager.IMPORTANCE_HIGH),
                ),
            )
        }

        private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
