package br.com.nexus.performance

object Profiles {
    private fun checked(commands: List<String>): String = buildString {
        appendLine("errors=0")
        appendLine("step() { echo \"\$ \$*\"; \"\$@\"; rc=\$?; echo \"[exit=\$rc]\"; if [ \"\$rc\" -ne 0 ]; then errors=1; fi; }")
        commands.forEach { appendLine("step $it") }
        appendLine("exit \$errors")
    }
    private val boost = listOf("am kill --user 0 com.aistra.hail", "am kill --user 0 org.fdroid.fdroid", "am kill --user 0 com.miui.daemon")
    private val settings = listOf(
        "wm size 540x1170", "wm density 234",
        "settings put system peak_refresh_rate 60.0", "settings put system min_refresh_rate 60.0",
        "settings put global window_animation_scale 0", "settings put global transition_animation_scale 0",
        "settings put global animator_duration_scale 0.25", "settings put global disable_window_blurs 1",
        "settings put global low_power 0", "cmd power set-mode 0", "cmd power set-fixed-performance-mode-enabled false",
        "settings put system POWER_PERFORMANCE_MODE_OPEN 1", "settings put system speed_mode 0",
        "settings put global always_finish_activities 0", "settings put system use_control_panel 0",
        "settings put secure long_press_timeout 250", "settings put system haptic_feedback_enabled 0",
        "settings put system sound_effects_enabled 0", "settings put system screen_optimize_mode 2",
        "settings put secure night_display_activated 0"
    )
    private val protect = listOf("com.whatsapp", "com.openai.chatgpt").flatMap { p -> listOf(
        "cmd deviceidle whitelist +$p", "am set-inactive $p false", "am set-standby-bucket $p active",
        "cmd appops set $p RUN_IN_BACKGROUND allow", "cmd appops set $p RUN_ANY_IN_BACKGROUND allow"
    ) }
    val full = checked(settings + protect + boost)
    val ram = checked(boost + listOf("am kill --user 0 com.google.android.inputmethod.latin", "am kill --user 0 com.google.android.apps.messaging"))

    // Only user-installed cached apps with large PSS. No force-stop or persistent restrictions.
    fun heavyRam(thresholdMb: Int, game: String): String {
        val threshold = if (thresholdMb in listOf(64, 100, 150)) thresholdMb * 1024 else 102400
        val safeGame = if (FrameSampler.validPackage(game)) game else "none"
        return """
            echo '===== RAM ANTES ====='
            grep '^MemAvailable:' /proc/meminfo
            third=§(pm list packages -3 --user 0 | sed 's/^package://')
            if [ -z "§third" ]; then echo 'Lista de apps indisponível'; exit 1; fi
            report=§(dumpsys -t 15 meminfo --oom)
            if ! printf '%s\n' "§report" | grep -q 'Total PSS by OOM adjustment:'; then
              echo 'Formato de memória indisponível; nenhuma ação realizada'; exit 1
            fi
            candidates=§(printf '%s\n' "§report" | awk -v min=__MIN__ '
              /Total PSS by OOM adjustment:/ {section=1; cached=0; next}
              section && /Total (PSS|RSS) by|^ *Total RAM:|^ *Free RAM:/ {section=0; cached=0}
              section && /\(pid [0-9]+/ {
                if(cached) {
                  size=§1; gsub(/[^0-9]/,"",size);
                  name=§2; if(name=="kB:"||name=="K:")name=§3;
                  sub(/:.*/,"",name);
                  if(size+0>=min && name ~ /^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+§/) print name;
                }
                next
              }
              section && /:[[:space:]]*Cached[[:space:]]*§/ {cached=1; next}
              section && /[0-9][KkBb ,]*:[[:space:]]*[A-Za-z]/ {cached=0}
            ' | sort -u)
            count=0
            errors=0
            for app in §candidates; do
              case "§app" in
                __GAME__|br.com.nexus.performance|com.whatsapp|com.whatsapp.w4b|com.openai.chatgpt|moe.shizuku.privileged.api) continue ;;
              esac
              if ! printf '%s\n' "§third" | grep -Fxq "§app"; then continue; fi
              echo "Solicitando liberação de cache: §app"
              if am kill --user 0 "§app"; then count=§((count+1)); else errors=1; fi
            done
            echo "Solicitações aceitas: §count (não confirma encerramento)"
            sleep 1
            echo '===== RAM DEPOIS ====='
            grep '^MemAvailable:' /proc/meminfo
            exit §errors
        """.trimIndent().replace("__MIN__", threshold.toString()).replace("__GAME__", safeGame).replace('§', ' No log clearing or graphics counter resets.
    val metrics = """
        echo '===== RAM ====='
        grep -E '^(MemTotal|MemAvailable|MemFree|SwapTotal|SwapFree):' /proc/meminfo
        echo '===== TELA ====='
        wm size
        wm density
        dumpsys display | grep mActiveSfDisplayMode
        echo '===== CPU ====='
        for p in /sys/devices/system/cpu/cpufreq/policy*; do
          echo "${'$'}p"
          cat "${'$'}p/scaling_min_freq" "${'$'}p/scaling_max_freq" 2>/dev/null
        done
        echo '===== TEMPERATURA ====='
        dumpsys thermalservice | grep 'Thermal Status'
    """.trimIndent()
    val diagnostic = metrics + "\n" + """
        echo '===== SISTEMA ====='
        date; getprop ro.product.model; getprop ro.build.version.release; id
        echo '===== RAM POR PROCESSO ====='
        dumpsys meminfo | sed -n '/Total PSS by process:/,+25p'
        echo '===== FLUIDEZ ====='
        for app in com.miui.home com.android.systemui com.openai.chatgpt com.whatsapp; do
          echo "${'$'}app"
          dumpsys gfxinfo "${'$'}app" | grep -iE 'Total frames rendered|Janky frames:|95th percentile|95th gpu percentile'
        done
        echo '===== ENCERRAMENTOS ====='
        logcat -d -s lowmemorykiller lmkd | tail -n 12
        echo '===== APPS DESATIVADOS ====='
        pm list packages -d --user 0
    """.trimIndent()
}
)
    }
    // Diagnostic is read-only. No log clearing or graphics counter resets.
    val metrics = """
        echo '===== RAM ====='
        grep -E '^(MemTotal|MemAvailable|MemFree|SwapTotal|SwapFree):' /proc/meminfo
        echo '===== TELA ====='
        wm size
        wm density
        dumpsys display | grep mActiveSfDisplayMode
        echo '===== CPU ====='
        for p in /sys/devices/system/cpu/cpufreq/policy*; do
          echo "${'$'}p"
          cat "${'$'}p/scaling_min_freq" "${'$'}p/scaling_max_freq" 2>/dev/null
        done
        echo '===== TEMPERATURA ====='
        dumpsys thermalservice | grep 'Thermal Status'
    """.trimIndent()
    val diagnostic = metrics + "\n" + """
        echo '===== SISTEMA ====='
        date; getprop ro.product.model; getprop ro.build.version.release; id
        echo '===== RAM POR PROCESSO ====='
        dumpsys meminfo | sed -n '/Total PSS by process:/,+25p'
        echo '===== FLUIDEZ ====='
        for app in com.miui.home com.android.systemui com.openai.chatgpt com.whatsapp; do
          echo "${'$'}app"
          dumpsys gfxinfo "${'$'}app" | grep -iE 'Total frames rendered|Janky frames:|95th percentile|95th gpu percentile'
        done
        echo '===== ENCERRAMENTOS ====='
        logcat -d -s lowmemorykiller lmkd | tail -n 12
        echo '===== APPS DESATIVADOS ====='
        pm list packages -d --user 0
    """.trimIndent()
}
