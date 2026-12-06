package br.com.nexus.performance;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;

/** Compatibility path for authorized ADB shell, avoiding UserService startup on MediaTek.
 *  newProcess is a legacy Shizuku API; may be unavailable on future servers.
 */
public final class RemoteShell {
    private static final int LIMIT = 48000;
    private RemoteShell() {}

    public static JSONObject run(String script) throws Exception {
        if (script == null || script.length() > 24000) return result(125, "Script inválido.");
        if (!Shizuku.pingBinder() || Shizuku.getUid() != 2000 ||
                Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return result(126, "Shizuku ADB não autorizado ou não iniciado.");
        }
        Method launch = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        launch.setAccessible(true);
        String guarded = "exec 2>&1\nif [ \"$(id -u)\" != 2000 ]; then echo 'UID incorreto; nenhuma alteração aplicada'; exit 126; fi\n" + script;
        Process process = (Process) launch.invoke(null, new String[]{"/system/bin/sh", "-c", guarded}, null, null);
        if (process == null) return result(125, "Shizuku não criou o processo.");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        InputStream stdout = null, stderr = null;
        boolean completed = false;
        try {
            process.getOutputStream().close();
            stdout = process.getInputStream();
            stderr = process.getErrorStream();
            Thread outReader = reader(stdout, buffer);
            Thread errReader = reader(stderr, buffer);
            FutureTask<Integer> wait = new FutureTask<>(() -> process.waitFor());
            Thread waiter = new Thread(wait, "nexus-shell-wait");
            waiter.setDaemon(true);
            waiter.start();
            int code;
            try {
                code = wait.get(90, TimeUnit.SECONDS);
                completed = true;
            } catch (TimeoutException e) {
                wait.cancel(true);
                code = 124;
                try { process.destroy(); } catch (Exception ignored) {}
            }
            outReader.join(1500);
            errReader.join(1500);
            String log;
            synchronized (buffer) { log = new String(buffer.toByteArray(), StandardCharsets.UTF_8); }
            if (buffer.size() >= LIMIT) log += "\n[Saída limitada a 48 KB]";
            if (code == 124) log += "\nTempo limite de execução. Confira alterações parciais.";
            return result(code, log);
        } finally {
            if (!completed) { try { process.destroy(); } catch (Exception ignored) {} }
            if (stdout != null) try { stdout.close(); } catch (Exception ignored) {}
            if (stderr != null) try { stderr.close(); } catch (Exception ignored) {}
        }
    }

    private static Thread reader(InputStream stream, ByteArrayOutputStream buffer) {
        Thread thread = new Thread(() -> {
            try {
                byte[] block = new byte[4096];
                int n;
                while ((n = stream.read(block)) != -1) synchronized (buffer) {
                    int keep = Math.min(n, LIMIT - buffer.size());
                    if (keep > 0) buffer.write(block, 0, keep);
                }
            } catch (Exception ignored) {}
        }, "nexus-shell-output");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static JSONObject result(int code, String output) throws Exception {
        return new JSONObject().put("code", code).put("output", output);
    }
}
