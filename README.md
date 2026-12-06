# Nexus Performance 1.0.1

Aplicativo Android local para o Redmi Note 9, MIUI 13 / Android 12. Interface escura verde, Kotlin + Compose, execução direta por Shizuku (ADB, UID 2000). Não exige root, não usa servidor próprio e não mantém monitoramento permanente em segundo plano.

## Gerar APK pelo GitHub (celular)
1. Abra Actions → Build Nexus Performance APK → Run workflow. A ação instala Gradle 8.7, JDK 17 e SDK 34, compila e executa lint. Não exige wrapper ou Android Studio local.
2. Após sucesso, baixe o artefato `Nexus-Performance-1.0.1`, extraia `app-debug.apk` e instale. O APK é assinado com chave de debug do runner; novas compilações em runners distintos podem gerar chaves diferentes, exigindo reinstalação. Não é um APK de publicação.
3. Inicie Shizuku pelo modo depuração sem fio. Abra Nexus, conecte/autorize e pressione ATIVAR DESEMPENHO. Após reiniciar o telefone, inicie Shizuku de novo se necessário. Não há inicialização automática.

## Perfil
Full Performance reaplica V17: 540×1170, 234 DPI, 60 Hz solicitados, escalas 0/0/0.25, modo de energia, opções de toque/cores, exceções WhatsApp/ChatGPT e `am kill` de três pacotes opcionais. Modo jogo reaplica o mesmo perfil (não altera o jogo). RAM Boost inclui também as tentativas de `am kill` do V16. Não altera o conjunto de pacotes desativados, DNS, ZRAM, proteções térmicas nem apaga dados. O perfil fixo é destinado ao Redmi Note 9; não aplique em outros aparelhos sem adaptar o script. Se necessário, aShell pode restaurar a tela com `wm size reset` e `wm density reset` (isso restaura o padrão de fábrica, não o perfil anterior).

O botão de diagnóstico é somente leitura. Indicadores medidos após execução ou atualização manual. Sem valores simulados. O editor salva um script localmente; pode copiar o perfil V17, não faz backup integral do sistema. Histórico limitado a 30 mil caracteres, privado no app. Cada comando do perfil registra seu código de saída; código 0 não prova que uma chave MIUI teve efeito. Scripts personalizados são executados somente após confirmação. Limite de 90 s por chamada, saída limitada a 48 KB; não execute scripts desconhecidos. Timeout pode deixar mudanças parciais e subprocessos independentes. Não feche o app durante a execução.

## Build e limitações
AGP 8.5.2 / Gradle 8.7 / Kotlin 2.0.20 / Compose BOM 2024.06.00 / Shizuku 13.1.5 / SDK 34 / minSdk 26. O CI usa Gradle instalado pela action, sem wrapper incompleto. A build da versão 1.0.1 e o teste em dispositivo ainda precisam ser feitos: este ambiente não dispõe de SDK Android/Gradle. O APK não está incluído. Na versão 1.0.1, o caminho UserService foi substituído pela API legada newProcess do Shizuku 13.1.5, para contornar falhas de inicialização em alguns aparelhos MediaTek. Ela pode deixar de funcionar em versões futuras do servidor. O shell verifica UID 2000 antes de qualquer comando. A autorização continua obrigatória. Teste primeiro o botão de conexão/indicadores. Não garante 60 FPS, 1,6 GB livres ou ganhos de desempenho. Os ajustes de energia e de interface dependem da MIUI e do hardware; exceções de bateria não impedem o lowmemorykiller.
