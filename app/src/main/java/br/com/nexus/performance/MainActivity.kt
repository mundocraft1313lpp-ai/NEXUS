package br.com.nexus.performance

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.delay
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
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
    private var foreground by mutableStateOf(false)
    private var liveRam by mutableStateOf(false)
    private var monitorRam by mutableStateOf(true)
    private var monitorFps by mutableStateOf(true)
    private var monitorRunning by mutableStateOf(false)
    private var targetFps by mutableIntStateOf(60)
    private var selectedGame by mutableStateOf("")
    private var selectedName by mutableStateOf("")
    private var layerOverride by mutableStateOf("")
    private var monitorMessage by mutableStateOf("Escolha o jogo e os indicadores.")
    private var ramThreshold by mutableIntStateOf(100)
    private var generation = 0
    private val prefs by lazy { getSharedPreferences("nexus_local", Context.MODE_PRIVATE) }
    private val binderReceived = Shizuku.OnBinderReceivedListener { main.post { refreshConnection() } }
    private val binderDead = Shizuku.OnBinderDeadListener { main.post { if (busy) resultLabel = "Shizuku desconectado; finalizando operação…"; refreshConnection() } }
    private val permission = Shizuku.OnRequestPermissionResultListener { _, grant -> main.post {
        refreshConnection()
        if (grant != PackageManager.PERMISSION_GRANTED) resultLabel = "Permissão não concedida. Autorize no Shizuku."
    } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        custom = prefs.getString("custom", "") ?: ""
        history = prefs.getString("history", "") ?: ""
        selectedGame = prefs.getString("monitor_game", "") ?: ""
        selectedName = prefs.getString("monitor_name", "") ?: ""
        targetFps = prefs.getInt("monitor_target", 60).let { if (it in listOf(30,45,60)) it else 60 }
        monitorFps = prefs.getBoolean("monitor_fps", true)
        monitorRam = prefs.getBoolean("monitor_ram", true)
        layerOverride = prefs.getString("monitor_layer", "") ?: ""
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permission)
        refreshConnection()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = green, onPrimary = Color(0xFF052E16), background = bg, surface = panel, onBackground = Color(0xFFF1F5F9), onSurface = Color(0xFFF1F5F9), onSurfaceVariant = Color(0xFFB5C2CF))) { Surface(color = bg, contentColor = Color(0xFFF1F5F9)) { Screen() } } }
    }
    override fun onResume() { super.onResume(); foreground = true; monitorRunning = MonitorService.running; refreshConnection() }
    override fun onPause() { foreground = false; super.onPause() }
    private fun refreshConnection() {
        if (closed) return
        authorized = false
        status = try {
            when {
                !Shizuku.pingBinder() -> "Shizuku não iniciado"
                Shizuku.getVersion() < 12 -> "Shizuku incompatível; atualize"
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "Permissão necessária"
                Shizuku.getUid() != 2000 -> "Inicie o Shizuku por ADB (sem root)"
                else -> { authorized = true; "Shizuku autorizado • ADB (shell sob demanda)" }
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
        busy = true
        resultLabel = "Executando $name via shell ADB…"
        output = "Iniciando conexão direta com Shizuku."
        generation += 1
        val token = generation
        worker.execute {
            try {
                // The shell verifies UID before running the requested script.
                val result = RemoteShell.run(script)
                val code = result.getInt("code")
                val log = result.optString("output")
                val metrics = if (code == 0) {
                    if (script == Profiles.metrics) log else {
                        val measurement = RemoteShell.run(Profiles.metrics)
                        measurement.optString("output")
                    }
                } else ""
                main.post {
                    if (closed || token != generation) return@post
                    if (metrics.isNotBlank()) updateMetrics(metrics)
                    val label = if (code == 0) "Concluído — código 0" else "Atenção — código $code; confira o registro"
                    resultLabel = label
                    output = log + if (metrics.isNotBlank() && script != Profiles.metrics) "\n\n===== MEDIÇÃO FINAL =====\n$metrics" else ""
                    record(name, label, output)
                    finishJob()
                }
            } catch (e: Exception) {
                main.post {
                    if (closed || token != generation) return@post
                    val detail = "Falha no shell ADB: ${e.cause?.message ?: e.message ?: e.javaClass.simpleName}. Confira o Shizuku e possíveis alterações parciais."
                    resultLabel = detail
                    output = detail
                    record(name, detail, "")
                    finishJob()
                }
            }
        }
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
    private fun finishJob() {
        busy = false
        generation += 1
        refreshConnection()
    }
    private fun copy(text: String) { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Nexus", text)) }
    override fun onDestroy() {
        closed = true
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permission)
        main.removeCallbacksAndMessages(null); worker.shutdownNow(); super.onDestroy()
    }

    private fun saveMonitor() {
        prefs.edit().putString("monitor_game", selectedGame).putString("monitor_name", selectedName)
            .putInt("monitor_target", targetFps).putBoolean("monitor_fps", monitorFps)
            .putBoolean("monitor_ram", monitorRam).putString("monitor_layer", layerOverride.trim()).apply()
    }
    private fun chooseGame() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase(Locale.ROOT) }
        if (apps.isEmpty()) { monitorMessage = "Nenhum aplicativo encontrado."; return }
        val labels = apps.map { it.loadLabel(packageManager).toString() + "\n" + it.activityInfo.packageName }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Selecione o jogo").setItems(labels) { _, index ->
            selectedGame = apps[index].activityInfo.packageName
            selectedName = apps[index].loadLabel(packageManager).toString()
            layerOverride = ""
            saveMonitor()
            monitorMessage = "Jogo selecionado. Inicie ou atualize o monitor."
        }.setNegativeButton("Cancelar", null).show()
    }
    private fun startMonitor() {
        if (!monitorRam && !monitorFps) { monitorMessage = "Ative ao menos um indicador."; return }
        refreshConnection()
        if (monitorFps && (!authorized || !FrameSampler.validPackage(selectedGame))) {
            monitorMessage = "Para FPS, autorize o Shizuku e selecione o jogo."; return
        }
        if (!Settings.canDrawOverlays(this)) {
            monitorMessage = "Permita exibição sobre outros apps e volte para iniciar."
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (e: Exception) { monitorMessage = "Abra Configurações e autorize janelas flutuantes para Nexus." }
            return
        }
        saveMonitor()
        try {
            startForegroundService(Intent(this, MonitorService::class.java)
                .putExtra("fps", monitorFps).putExtra("ram", monitorRam).putExtra("target", targetFps)
                .putExtra("package", selectedGame).putExtra("layer", layerOverride.trim()))
            monitorMessage = "Monitor solicitado. Abra o jogo para medir FPS."
        } catch (e: Exception) { monitorMessage = "Não foi possível iniciar: " + e.message }
    }
    private fun stopMonitor() {
        stopService(Intent(this, MonitorService::class.java))
        monitorMessage = "Monitor desativado."
    }
    private fun openGame() {
        try {
            val intent = packageManager.getLaunchIntentForPackage(selectedGame)
            if (intent != null) startActivity(intent) else monitorMessage = "Não foi possível abrir o jogo."
        } catch (e: Exception) { monitorMessage = "Não foi possível abrir o jogo." }
    }
    private fun refreshLiveRam() {
        val memory = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        ram = "%.2f GiB".format(Locale("pt","BR"), memory.availMem / 1073741824.0)
    }
    @Composable private fun MonitorPanel() {
        Text("GAME MONITOR", color = green, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("FPS estimado pela superfície do jogo. Sem dados compatíveis, mostra —.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { chooseGame() }, modifier = Modifier.fillMaxWidth()) { Text(if (selectedName.isBlank()) "Selecionar jogo" else selectedName) }
        Text("Meta de FPS (referência, não limite forçado)", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30,45,60).forEach { value -> FilterChip(selected = targetFps == value, onClick = { targetFps = value; saveMonitor() }, label = { Text("$value FPS") }) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("FPS flutuante", modifier = Modifier.weight(1f).padding(top = 12.dp))
            Switch(checked = monitorFps, onCheckedChange = { monitorFps = it; saveMonitor() })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("RAM flutuante", modifier = Modifier.weight(1f).padding(top = 12.dp))
            Switch(checked = monitorRam, onCheckedChange = { monitorRam = it; saveMonitor() })
        }
        Button(onClick = { startMonitor() }, modifier = Modifier.fillMaxWidth()) { Text(if (monitorRunning) "ATUALIZAR MONITOR" else "ATIVAR MONITOR FLUTUANTE") }
        OutlinedButton(onClick = { stopMonitor() }, modifier = Modifier.fillMaxWidth()) { Text("PARAR MONITOR") }
        OutlinedButton(onClick = { openGame() }, enabled = selectedGame.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("ABRIR JOGO") }
        Text(if (monitorRunning) "Monitor ativo • $monitorMessage" else monitorMessage, color = green, style = MaterialTheme.typography.bodySmall)
        Text("Se houver várias superfícies, liste-as com o jogo aberto e informe a camada BLAST exata. O nome pode mudar ao reabrir o jogo.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = layerOverride, onValueChange = { if(it.length <= 400) layerOverride = it }, label = { Text("Camada FPS opcional") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { execute("Superfícies FPS", "dumpsys -t 2 SurfaceFlinger --list") }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("LISTAR SUPERFÍCIES") }
        Text("O monitor usa recursos enquanto ligado. Feche pelo × ou botão Parar.", style = MaterialTheme.typography.bodySmall)
    }
    @Composable private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        var dialog by remember { mutableStateOf(false) }
        val tabs = listOf("Início", "Gamer", "Comandos", "Histórico")
        LaunchedEffect(foreground, liveRam) {
            while (foreground) {
                monitorRunning = MonitorService.running
                if (liveRam) refreshLiveRam()
                delay(1000)
            }
        }
        Column(Modifier.fillMaxSize().background(bg).padding(horizontal = 14.dp)) {
            Spacer(Modifier.height(14.dp))
            Text("NEXUS", color = green, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            Text("PERFORMANCE  /  1.0.2", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB5C2CF))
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("RAM em tempo real", modifier = Modifier.weight(1f).padding(top = 12.dp))
                            Switch(checked = liveRam, onCheckedChange = { liveRam = it })
                        }
                        Text("RAM disponível estimada pelo Android; não é ganho garantido.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { execute("Full Performance V17", Profiles.full) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("ATIVAR DESEMPENHO", fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = { execute("RAM Boost V16", Profiles.ram) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("RAM BOOST") }
                        Text("LIMPEZA DE RAM INTELIGENTE", color = green, style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(64,100,150).forEach { v -> FilterChip(selected = ramThreshold == v, onClick = { ramThreshold = v }, label = { Text("$v MB") }) }
                        }
                        OutlinedButton(onClick = { execute("Limpeza de cache pesado", Profiles.heavyRam(ramThreshold, selectedGame)) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("LIMPAR PROCESSOS PESADOS") }
                        Text("Analisa PSS de apps em cache e pede ao Android para encerrar apenas os elegíveis. Não força parada nem bloqueia serviços; apps podem reabrir.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { execute("Modo jogo (perfil V17)", Profiles.full) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("MODO JOGO") }
                        OutlinedButton(onClick = { execute("Diagnóstico", Profiles.diagnostic) }, enabled = authorized && !busy, modifier = Modifier.fillMaxWidth()) { Text("DIAGNÓSTICO COMPLETO") }
                        TextButton(onClick = { execute("Medição", Profiles.metrics) }, enabled = authorized && !busy) { Text("Testar conexão / atualizar indicadores") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = green)
                        Text(resultLabel, color = if (resultLabel.startsWith("Falha") || resultLabel.startsWith("Atenção")) Color(0xFFFFCC80) else green)
                        Text("Registro da última execução", fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { copy(output) }) { Text("Copiar registro") }
                        Text(output, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                    1 -> { MonitorPanel() }
                    2 -> {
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
            Text("Sem root • Monitor opcional • Mantenha o app aberto ao executar", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9CA3AF), modifier = Modifier.padding(bottom = 10.dp))
        }
        if (dialog) AlertDialog(onDismissRequest = { dialog = false }, title = { Text("Executar script personalizado?") }, text = { Text("O script será executado com privilégios ADB no seu dispositivo. Confira todos os comandos antes de continuar.") }, confirmButton = { TextButton(onClick = { dialog = false; execute("Personalizado", custom) }) { Text("Executar") } }, dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancelar") } })
    }
    @Composable private fun Metric(name: String, value: String, modifier: Modifier = Modifier) {
        Surface(modifier = modifier, color = panel, shape = MaterialTheme.shapes.medium) { Column(Modifier.padding(10.dp)) { Text(name, style = MaterialTheme.typography.labelSmall, color = Color(0xFFB5C2CF)); Text(value, color = green, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) } }
    }
}
