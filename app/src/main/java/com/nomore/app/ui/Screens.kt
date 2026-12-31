package com.nomore.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.Settings as SystemSettings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nomore.app.Blocklist
import com.nomore.app.BlockerVpnService
import com.nomore.app.MainActivity
import com.nomore.app.Protection
import com.nomore.app.R
import com.nomore.app.Settings
import com.nomore.app.core.Domains
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_PASSWORD = 6

@Composable
fun NoMoreApp(
    resumes: Int,
    unlocked: Boolean,
    onUnlockedChange: (Boolean) -> Unit,
    reason: String?,
    onReasonHandled: () -> Unit,
) {
    val context = LocalContext.current
    var hasPassword by remember { mutableStateOf(Settings.hasPassword) }
    var armed by remember { mutableStateOf(Settings.armed) }
    var askToUnlock by rememberSaveable { mutableStateOf(false) }

    when {
        !hasPassword -> CreatePasswordScreen { hasPassword = true }
        !armed -> SetupScreen(resumes) {
            Protection.arm(context)
            armed = true
        }
        unlocked -> ManageScreen(
            onLock = { onUnlockedChange(false) },
            onDisarmed = {
                onUnlockedChange(false)
                armed = false
            },
        )
        else -> HomeScreen(resumes) { askToUnlock = true }
    }

    if (armed && askToUnlock && !unlocked) {
        PasswordDialog(
            "A senha libera os ajustes, a pausa e a desinstalação.",
            onDismiss = { askToUnlock = false },
            onSuccess = {
                askToUnlock = false
                onUnlockedChange(true)
            },
        )
    }
    if (armed && reason == MainActivity.REASON_GUARD) {
        PasswordDialog(
            "Essa tela pode remover a proteção. Com a senha, ela fica liberada por 3 minutos.",
            onDismiss = onReasonHandled,
            onSuccess = {
                Settings.pauseGuard()
                onReasonHandled()
                toast(context, "Liberado por 3 minutos")
            },
        )
    }
}

@Composable
private fun CreatePasswordScreen(onCreated: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Screen {
        Title("Crie a sua senha", "Ela será pedida para desligar o bloqueio, liberar um site ou desinstalar o NoMore.")
        PasswordFields(password, { password = it }, confirmation, { confirmation = it })
        Section("Antes de continuar") {
            Body("Não existe recuperação de senha. Guarde-a em um lugar seguro.")
            Body("Se o bloqueio é para você, peça a alguém de confiança para criar e guardar a senha. Funciona melhor.")
        }
        PrimaryButton(
            if (saving) "Salvando…" else "Continuar",
            enabled = !saving && password.length >= MIN_PASSWORD && password == confirmation,
        ) {
            saving = true
            scope.launch {
                withContext(Dispatchers.Default) { Settings.setPassword(password) }
                onCreated()
            }
        }
    }
}

@Composable
private fun PasswordFields(
    password: String,
    onPassword: (String) -> Unit,
    confirmation: String,
    onConfirmation: (String) -> Unit,
) {
    PasswordField(
        password, onPassword, "Nova senha",
        error = "Use pelo menos $MIN_PASSWORD caracteres".takeIf { password.isNotEmpty() && password.length < MIN_PASSWORD },
    )
    PasswordField(
        confirmation, onConfirmation, "Repita a senha",
        error = "As senhas não são iguais".takeIf { confirmation.isNotEmpty() && confirmation != password },
    )
}

@Composable
private fun SetupScreen(resumes: Int, onFinished: () -> Unit) {
    val context = LocalContext.current
    val running by BlockerVpnService.running.collectAsState()
    val admin = remember(resumes) { Protection.isAdmin(context) }
    val guard = remember(resumes) { Protection.isGuardEnabled(context) }

    Screen {
        Title("Ative a proteção", "O Android exige que você autorize cada etapa.")
        Section("Obrigatório") {
            RequiredChecks(running, admin, guard)
        }
        if (Build.VERSION.SDK_INT >= 33 && (!guard || !admin)) RestrictedSettingsHelp()
        Section("Recomendado") {
            RecommendedChecks(resumes)
        }
        PrimaryButton("Concluir e trancar com a senha", enabled = running && admin && guard, onClick = onFinished)
    }
}

@Composable
private fun RequiredChecks(running: Boolean, admin: Boolean, guard: Boolean) {
    val context = LocalContext.current
    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) BlockerVpnService.start(context)
    }
    CheckRow("Bloqueio por VPN", "Filtra os sites dentro do próprio celular.", running, "Ligar") {
        val request = VpnService.prepare(context)
        if (request == null) BlockerVpnService.start(context) else vpnPermission.launch(request)
    }
    CheckRow("Administrador do dispositivo", "Impede a desinstalação direta.", admin, "Ativar") {
        open(
            context,
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Protection.admin(context)),
        )
    }
    CheckRow(
        "Acessibilidade",
        "Pede a senha nas telas de desinstalar e de desligar a VPN. Na lista, toque em NoMore e ligue.",
        guard, "Ativar",
    ) { open(context, Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
}

@Composable
private fun RestrictedSettingsHelp() {
    val context = LocalContext.current
    Section("Apareceu “Configuração restrita”?") {
        Body(
            "O Android faz isso com apps instalados fora da Play Store. Abra os dados do app, toque nos três " +
                "pontos no canto superior, escolha “Permitir configurações restritas” e tente de novo.",
        )
        SecondaryButton("Abrir dados do app") {
            open(context, Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)))
        }
    }
}

@SuppressLint("BatteryLife") // O bloqueio precisa continuar ligado o tempo todo.
@Composable
private fun RecommendedChecks(resumes: Int) {
    val context = LocalContext.current
    var answers by remember { mutableIntStateOf(0) }
    val battery = remember(resumes) { Protection.ignoresBattery(context) }
    CheckRow("Bateria sem restrição", "Evita que o sistema feche o bloqueio.", battery, "Permitir") {
        open(context, Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri(context)))
    }
    if (Build.VERSION.SDK_INT >= 33) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answers++ }
        val granted = remember(resumes, answers) {
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
        CheckRow("Notificações", "Avisa se a proteção cair.", granted, "Permitir") { launcher.launch(permission) }
    }
    Body(
        "Nas configurações de VPN, toque na engrenagem do NoMore e ligue “VPN sempre ativa”. " +
            "Deixe “Bloquear conexões sem VPN” desligado, senão a internet para.",
    )
    SecondaryButton("Abrir configurações de VPN") { open(context, Intent(SystemSettings.ACTION_VPN_SETTINGS)) }
}

@Composable
private fun HomeScreen(resumes: Int, onManage: () -> Unit) {
    val context = LocalContext.current
    val running by BlockerVpnService.running.collectAsState()
    val admin = remember(resumes) { Protection.isAdmin(context) }
    val guard = remember(resumes) { Protection.isGuardEnabled(context) }
    val privateDns = remember(resumes) { Protection.privateDnsHost(context) }
    val complete = running && admin && guard
    val count = remember(resumes) { Settings.blockedCount }

    Screen {
        StatusCard(running, complete)
        if (!complete) Section("Falta corrigir") { RequiredChecks(running, admin, guard) }
        if (privateDns != null) Section("DNS particular ativo") {
            Body(
                "O celular está usando “$privateDns”, que pode passar por fora do bloqueio. " +
                    "Em Configurações > Rede > DNS particular, escolha Automático.",
            )
            SecondaryButton("Abrir configurações de rede") {
                open(context, Intent(SystemSettings.ACTION_WIRELESS_SETTINGS))
            }
        }
        if (running && BlockerVpnService.lockdown) Section("Internet parada?") {
            Body("Desligue “Bloquear conexões sem VPN” nas configurações de VPN do Android. A senha será pedida.")
        }
        Section("Resumo") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stat(format(Blocklist.size), "sites na lista", Modifier.weight(1f))
                Stat(format(count), "acessos bloqueados", Modifier.weight(1f))
            }
            Body("Lista de ${date(Blocklist.updatedAt)}. Atualiza toda semana no Wi-Fi.")
        }
        TestSiteSection()
        BlockSiteSection()
        SecondaryButton("Ajustes e desinstalação (com senha)", onClick = onManage)
    }
}

@Composable
private fun StatusCard(running: Boolean, complete: Boolean) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) =
        if (complete) colors.primaryContainer to colors.onPrimaryContainer else colors.errorContainer to colors.onErrorContainer
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = background, contentColor = foreground),
    ) {
        Row(
            Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_shield), contentDescription = null, Modifier.size(44.dp))
            Column {
                Text(
                    when {
                        complete -> "Proteção ativa"
                        running -> "Proteção incompleta"
                        else -> "Proteção desligada"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    when {
                        complete -> "Pornografia, hentai e gore bloqueados."
                        running -> "Os sites estão bloqueados, mas o app pode ser removido sem senha."
                        else -> "Os sites não estão sendo bloqueados agora."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) = Column(modifier) {
    Text(value, style = MaterialTheme.typography.headlineSmall)
    Body(label)
}

@Composable
private fun TestSiteSection() {
    var result by remember { mutableStateOf<String?>(null) }
    Section("Um site está bloqueado?") {
        DomainInput("Conferir") { host ->
            result = if (Blocklist.engine.isBlocked(host)) "$host está bloqueado." else "$host está liberado."
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun BlockSiteSection() {
    val context = LocalContext.current
    Section("Bloquear mais um site") {
        Body("Adicionar não pede senha. Remover, sim.")
        DomainInput("Bloquear") { host ->
            Settings.userBlocked += host
            Blocklist.rebuild()
            toast(context, "$host bloqueado")
        }
    }
}

@Composable
private fun DomainInput(action: String, onDomain: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; invalid = false },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Endereço do site") },
        placeholder = { Text("exemplo.com") },
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) ({ Text("Digite um endereço como exemplo.com") }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    SecondaryButton(action, enabled = text.isNotBlank()) {
        val host = Domains.normalize(text)?.removePrefix("www.")
        if (host == null || '.' !in host) {
            invalid = true
        } else {
            onDomain(host)
            text = ""
        }
    }
}

@Composable
private fun ManageScreen(onLock: () -> Unit, onDisarmed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var blocked by remember { mutableStateOf(Settings.userBlocked) }
    var allowed by remember { mutableStateOf(Settings.userAllowed) }
    var updating by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    BackHandler(onBack = onLock)

    // O Android conclui a saída do administrador em segundo plano; antes disso a desinstalação falha.
    LaunchedEffect(removing) {
        if (!removing) return@LaunchedEffect
        Protection.disarm(context)
        repeat(20) { if (Protection.isAdmin(context) || BlockerVpnService.running.value) delay(150) }
        open(context, Intent(Intent.ACTION_DELETE, packageUri(context)))
        onDisarmed()
    }

    Screen {
        Title("Ajustes", "Esta área se tranca quando você sai do app.")
        Section("Sites liberados") {
            Body("Para corrigir um bloqueio por engano.")
            DomainInput("Liberar") { host ->
                allowed = allowed + host
                Settings.userAllowed = allowed
                Blocklist.rebuild()
            }
            DomainList(allowed) { host ->
                allowed = allowed - host
                Settings.userAllowed = allowed
                Blocklist.rebuild()
            }
        }
        if (blocked.isNotEmpty()) Section("Sites que você bloqueou") {
            DomainList(blocked) { host ->
                blocked = blocked - host
                Settings.userBlocked = blocked
                Blocklist.rebuild()
            }
        }
        Section("Listas") {
            Body("${format(Blocklist.size)} sites, de ${date(Blocklist.updatedAt)}. A atualização baixa cerca de 45 MB.")
            SecondaryButton(if (updating) "Atualizando…" else "Atualizar agora", enabled = !updating) {
                updating = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { Blocklist.update(context.applicationContext) }
                    updating = false
                    toast(context, if (ok) "Listas atualizadas" else "Sem conexão com as listas. Tente mais tarde.")
                }
            }
        }
        ChangePasswordSection()
        Section("Configurações do Android") {
            Body("Libera por 3 minutos as telas de VPN, acessibilidade e dados do app.")
            SecondaryButton("Abrir configurações de VPN") {
                Settings.pauseGuard()
                open(context, Intent(SystemSettings.ACTION_VPN_SETTINGS))
            }
        }
        Section("Remover a proteção") {
            SecondaryButton("Desligar o bloqueio", enabled = !removing) {
                Protection.disarm(context)
                onDisarmed()
            }
            SecondaryButton(if (removing) "Removendo…" else "Desinstalar o NoMore", enabled = !removing) { removing = true }
        }
        PrimaryButton("Trancar", onClick = onLock)
    }
}

@Composable
private fun DomainList(domains: Set<String>, onRemove: (String) -> Unit) {
    domains.sorted().forEach { host ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(host, Modifier.weight(1f))
            TextButton({ onRemove(host) }) { Text("Remover") }
        }
    }
}

@Composable
private fun ChangePasswordSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    Section("Trocar a senha") {
        PasswordFields(password, { password = it }, confirmation, { confirmation = it })
        SecondaryButton("Salvar nova senha", enabled = password.length >= MIN_PASSWORD && password == confirmation) {
            val chosen = password
            password = ""
            confirmation = ""
            scope.launch {
                withContext(Dispatchers.Default) { Settings.setPassword(chosen) }
                toast(context, "Senha trocada")
            }
        }
    }
}

private fun open(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        toast(context, "Este celular não tem essa tela. Procure nas Configurações.")
    }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)
private fun format(number: Number) = NumberFormat.getIntegerInstance().format(number)
private fun date(millis: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
