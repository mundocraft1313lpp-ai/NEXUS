package br.com.nexus.performance

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val green = Color(0xFF4ADE80)
    private val bg = Color(0xFF090C12)
    private val panel = Color(0xFF151B25)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var status by mutableStateOf("Verificando Shizuku…")
    private var authorized by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var ram by mutableStateOf("—")
    private var hz by mutableStateOf("—")
    private var resolution by mutableStateOf("—")
    private var dpi by mutableStateOf("—")
    private var output by mutableStateOf("Nenhuma execução nesta sessão.")
    private var resultLabel by mutableStateOf("Pronto para começar")
    private var history by mutableStateOf("")
    private var custom by mutableStateOf("")
    private var closed = false
    private var pending: Pair<String,String>? = null
    private var bound = false
    private var generation = 0
    private val prefs by lazy { getSharedPreferences("nexus_local", Context.MODE_PRIVATE) }
    private val args by lazy { Shizuku.UserServiceArgs(ComponentName(this, ShellService::class.java)).daemon(false).processNameSuffix("nexus_shell").tag("nexus_shell").version(1) }
    private val binderReceived = Shizuku.OnBinderReceivedListener { main.post { refreshConnection() } }
    private val binderDead = Shizuku.OnBinderDeadListener { main.post { if (busy) fail("Shizuku desconectado. Confira alterações parciais."); refreshConnection() } }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, grant -> main.post {
        refreshConnection()
        if (grant != PackageManager.PERMISSION_GRANTED) resultLabel = "Permissão não concedida. Autorize no Shizuku."
    } }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            main.post {
                val job = pending ?: return@post
                if (!busy || closed || binder == null) return@post
                pending = null
                val token = generation
                worker.execute {
                    try {
                        val service = IShellService.Stub.asInterface(binder)
                        val r = JSONObject(service.execute(job.second))
                        val code = r.getInt("code")
                        val text = r.optString("output")
                        val m = JSONObject(service.execute(Profiles.metrics))
                        val metrics = m.optString("output")
                        main.post {
                            if (closed || token != generation) return@post
                            updateMetrics(metrics)
                            val result = if (code == 0) "Concluído — código 0" else "Atenção — código $code; confira o registro"
                            output = "$text\n\n===== MEDIÇÃO FINAL =====\n$metrics"
                            resultLabel = result
                            record(job.first, result, output)
                            finishJob()
                        }
                    } catch (e: Exception) {
                        main.post { if (!closed && token == generation) fail("Falha: ${e.message}. Confira alterações parciais.") }
                    }
                }
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) { main.post { if (busy) fail("Serviço interrompido; confira alterações parciais.") } }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        custom = prefs.getString("custom", "") ?: ""
        history = prefs.getString("history", "") ?: ""
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permission)
        refreshConnection()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = green, onPrimary = Color(0xFF052E16), background = bg, surface = panel)) { Screen() } }
    }
    override fun onResume() { super.onResume(); refreshConnection() }
    private fun refreshConnection() {
        if (closed) return
        authorized = false
        status = try {
            when {
                !Shizuku.pingBinder() -> "Shizuku não iniciado"
                Shizuku.getVersion() < 12 -> "Shizuku incompatível; atualize"
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Permissão necessária"
                Shizuku.getUid() != 2000 -> "Inicie o Shizuku por ADB (sem root)"
                else -> { authorized = true; "Shizuku autorizado • ADB" }
            }
        } catch (e: Exception) { "Shizuku indisponível" }
    }
    private fun authorize() {
        try {
            if (!Shizuku.pingBinder()) {
                val intent = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (intent != null) startActivity(intent) else resultLabel = "Instale e inicie o Shizuku primeiro."
            } else if (Shizuku.getVersion() < 12) resultLabel = "Atualize o Shizuku."
            else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                if (Shizuku.shouldShowRequestPermissionRationale()) resultLabel = "Autorize o Nexus manualmente no Shizuku."
                else Shizuku.requestPermission(11)
            } else refreshConnection()
        } catch (e: Exception) { resultLabel = "Erro: ${e.message}" }
    }
    private fun execute(name: String, script: String) {
        if (busy) return
        refreshConnection()
        if (!authorized) { resultLabel = "Conecte e autorize o Shizuku primeiro."; return }
        busy = true; resultLabel = "Executando $name…"; pending = name to script
        generation += 1
        val token = generation
        try { bound = true; Shizuku.bindUserService(args, connection) }
        catch (e: Exception) { fail("Não foi possível conectar: ${e.message}"); return }
        main.postDelayed({ if (!closed && busy && token == generation && pending != null) fail("Tempo limite ao conectar ao serviço.") }, 12000)
        main.postDelayed({ if (!closed && busy && token == generation) fail("Tempo limite da operação; verifique o sistema antes de repetir.") }, 195000)
    }
    private fun updateMetrics(m: String) {
        ram = Regex("(?m)^MemAvailable:\\s*(\\d+)").find(m)?.groupValues?.get(1)?.toLongOrNull()?.let { "%.2f GiB".format(Locale("pt","BR"), it / 1048576.0) } ?: "—"
        hz = Regex("refreshRate=([0-9.]+)").find(m)?.groupValues?.get(1)?.let { "$it Hz" } ?: "—"
        resolution = Regex("Override size: (\\d+x\\d+)").find(m)?.groupValues?.get(1) ?: Regex("Physical size: (\\d+x\\d+)").find(m)?.groupValues?.get(1) ?: "—"
        dpi = (Regex("Override density: (\\d+)").find(m)?.groupValues?.get(1) ?: Regex("Physical density: (\\d+)").find(m)?.groupValues?.get(1))?.let { "$it DPI" } ?: "—"
    }
    private fun record(name: String, result: String, log: String) {
        val date = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        history = ("$date • $name\n$result\n${log.take(5000)}\n\n" + history).take(30000)
        prefs.edit().putString("history", history).apply()
    }
    private fun fail(message: String) {
        output = message; resultLabel = message; record(pending?.first ?: "Operação", message, "")
        finishJob()
    }
    private fun finishJob() {
        pending = null; busy = false; generation += 1
        if (bound) { bound = false; runCatching { Shizuku.unbindUserService(args, connection, true) } }
        refreshConnection()
    }
    private fun copy(text: String) { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Nexus", text)) }
    override fun onDestroy() {
        closed = true
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permission)
        if (bound) runCatching { Shizuku.unbindUserService(args, connection, true) }
        main.removeCallbacksAndMessages(null); worker.shutdownNow(); super.onDestroy()
    }
    @Composable private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        var dialog by remember { mutableStateOf(false) }
        val tabs = listOf("Início", "Comandos", "Histórico")
        Column(Modifier.fillMaxSize().background(bg).padding(horizontal = 14.dp)) {
            Spacer(Modifier.height(14.dp))
            Text("NEXUS", color = green, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            Text("PERFORMANCE  /  1.0", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB5C2CF))
            Spacer(Modifier.height(12.dp))
            Surface(color = panel, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(status, color = if (authorized) green else Color(0xFFFFCC80))
                    if (!authorized) TextButton(onClick = { authorize() }, enabled = !busy) { Text("Conectar / autorizar") }
                }
            }
            TabRow(selectedTabIndex = tab, containerColor = bg, contentColor = green) { tabs.forEachIndexed { i, label -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) }) } }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tab) {
                    0 -> {
                        Text("PERFIL V17 • 540 × 1170", color = green, style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Metric("RAM disponível", ram, Modifier.weight(1f)); Metric("Tela real", hz, Modifier.weight(1f)) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Metric("Resolução", resolution, Modifier.weight(1f)); Metric("Densidade", dpi, Modifier.weight(1f)) }
                        Text("Medições sob demanda; não representam FPS ou RAM garantidos.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { execute("Full Performance V17", Profiles.full) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("ATIVAR DESEMPENHO", fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = { execute("RAM Boost V16", Profiles.ram) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("RAM BOOST") }
                        OutlinedButton(onClick = { execute("Modo jogo (perfil V17)", Profiles.full) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("MODO JOGO") }
                        OutlinedButton(onClick = { execute("Diagnóstico", Profiles.diagnostic) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("DIAGNÓSTICO COMPLETO") }
                        TextButton(onClick = { execute("Medição", Profiles.metrics) }, enabled = authorized && !busy) { Text("Atualizar indicadores") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = green)
                        Text(resultLabel, color = green)
                        Text("Registro da última execução", fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { copy(output) }) { Text("Copiar registro") }
                        Text(output, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    1 -> {
                        Text("Comando personalizado", style = MaterialTheme.typography.titleMedium)
                        Text("Somente comandos que você confia. Executados como ADB, sem root. Alterações podem ser irreversíveis.", color = Color(0xFFFFCC80), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = custom, onValueChange = { if (it.length <= 16000) custom = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp), label = { Text("Script shell") }, minLines = 5, enabled = !busy)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { prefs.edit().putString("custom", custom).apply(); resultLabel = "Comando salvo localmente" }, enabled = !busy) { Text("Salvar") }
                            Button(onClick = { dialog = true }, enabled = authorized && !busy && custom.isNotBlank()) { Text("Executar") }
                        }
                        TextButton(onClick = { custom = Profiles.full; prefs.edit().putString("custom", custom).apply() }, enabled = !busy) { Text("Carregar V17 no editor") }
                        TextButton(onClick = { copy(Profiles.full) }) { Text("Copiar backup do script V17") }
                        Text(resultLabel, color = green)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(output, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    else -> {
                        Text("Histórico local", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { copy(history) }) { Text("Copiar") }
                            TextButton(onClick = { history = ""; prefs.edit().remove("history").apply() }, enabled = !busy) { Text("Limpar") }
                        }
                        Text(history.ifBlank { "Nenhuma operação registrada." }, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            Text("Sem root • Sem serviço permanente • Mantenha o app aberto ao executar", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9CA3AF), modifier = Modifier.padding(bottom = 10.dp))
        }
        if (dialog) AlertDialog(onDismissRequest = { dialog = false }, title = { Text("Executar script personalizado?") }, text = { Text("O script será executado com privilégios ADB no seu dispositivo. Confira todos os comandos antes de continuar.") }, confirmButton = { TextButton(onClick = { dialog = false; execute("Personalizado", custom) }) { Text("Executar") } }, dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancelar") } })
    }
    @Composable private fun Metric(name: String, value: String, modifier: Modifier = Modifier) {
        Surface(modifier = modifier, color = panel, shape = MaterialTheme.shapes.medium) { Column(Modifier.padding(10.dp)) { Text(name, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB5C2CF)); Text(value, color = green, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } }
    }
}
