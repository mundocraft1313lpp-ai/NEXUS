package br.com.nexus.performance;

import android.system.Os;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Shizuku creates this Binder in its shell-privileged UserService process. */
public final class ShellService extends IShellService.Stub {
    private volatile Process active;
    public ShellService() {}
    @Override public synchronized String execute(String script) {
        if (Os.getuid() != 2000) return result(126, "Este app exige Shizuku iniciado por ADB (UID 2000), não root.");
        if (script == null || script.length() > 24000) return result(125, "Script inválido ou grande demais.");
        final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            Process p = new ProcessBuilder("/system/bin/sh", "-c", script).redirectErrorStream(true).start();
            active = p;
            p.getOutputStream().close();
            Thread reader = new Thread(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] buf = new byte[4096]; int n;
                    while ((n = in.read(buf)) != -1) synchronized (bytes) {
                        int keep = Math.min(n, 48000 - bytes.size());
                        if (keep > 0) bytes.write(buf, 0, keep);
                    }
                } catch (Exception ignored) { }
            });
            reader.setDaemon(true); reader.start();
            boolean done = p.waitFor(90, TimeUnit.SECONDS);
            if (!done) { p.destroyForcibly(); }
            reader.join(1500);
            String out; synchronized (bytes) { out = new String(bytes.toByteArray(), StandardCharsets.UTF_8); }
            if (bytes.size() >= 48000) out += "\n[Saída limitada a 48 KB]";
            return result(done ? p.exitValue() : 124, out + (done ? "" : "\nTempo limite de 90 s. O shell foi interrompido; confira alterações parciais."));
        } catch (Exception e) { return result(125, e.toString()); }
        finally { active = null; }
    }
    private static String result(int code, String out) {
        try { return new JSONObject().put("code", code).put("output", out).toString(); }
        catch (Exception e) { return "{\"code\":125,\"output\":\"Erro ao montar resultado\"}"; }
    }
    @Override public void destroy() { Process p = active; if (p != null) p.destroyForcibly(); System.exit(0); }
}
