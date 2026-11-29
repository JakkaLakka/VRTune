package com.vrtune.optimizer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Optional "Auto-apply" (off by default): applies a game's saved VRTune settings when it is opened from the
 * normal Quest library, not only through VRTune's Apply and Launch.
 *
 * It reads the system's app-start events over its own ADB connection. That read blocks until an app starts,
 * so between launches it does no work. When a tuned game's process starts, its settings are set right away,
 * before the game reads them during start-up. When an untuned VR game starts, VRTune's settings are cleared
 * so one game's tuning never carries over to another. Visible as an ongoing notification while it's on.
 */
public final class AutoApply extends Service {
    private static final String CHANNEL = "auto_apply";

    /** True while the service is running (keeps the main ADB connection ready so settings land instantly). */
    static volatile boolean running;

    static boolean isEnabled(Context c) {
        return prefs(c).getBoolean("auto_apply", false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("auto_apply", on).apply();
        if (on) start(c);
        else c.stopService(new Intent(c, AutoApply.class));
    }

    /** Starts the service if the setting is on (also used after a reboot). */
    static void start(Context c) {
        if (!isEnabled(c)) return;
        try {
            c.startForegroundService(new Intent(c, AutoApply.class));
        } catch (Exception ignored) {
            // e.g. background-start limits; it starts next time VRTune opens
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    // ---- service ----

    private volatile boolean stop;
    private volatile AdbShell conn;
    private Thread thread;
    private final Set<String> vrGames = new HashSet<>();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        if (thread == null || !thread.isAlive()) {
            stop = false;
            running = true;
            thread = new Thread(this::loop, "auto-apply");
            thread.start();
        }
        return START_STICKY;
    }

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Auto-apply", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("VRTune · Auto-apply is on")
                .setContentText("Tuned games get their settings when opened from the library")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else
            startForeground(2, n);
    }

    private void loop() {
        // Which installed apps are VR games, so untuned ones get VRTune's settings cleared (not 2D/system apps).
        try {
            for (Games.Game g : Games.scan(this)) if (g.vr) vrGames.add(g.pkg);
        } catch (Exception ignored) {
        }
        long backoff = 5_000;
        while (!stop) {
            try {
                conn = Adb.get(this).openExtra();
                backoff = 5_000;
                // Only events from now on (the device clock is the same one the app uses).
                String since = String.format(Locale.US, "%.3f", System.currentTimeMillis() / 1000.0);
                conn.stream("logcat -b events -v raw -s am_proc_start -T '" + since + "'", line -> {
                    if (stop) return false;
                    onAppStart(line);
                    return true;
                });
            } catch (Exception e) {
                if (stop) break;
                android.util.Log.w("VRTuneAuto", "watch stopped, retrying: " + e);
            } finally {
                AdbShell c = conn;
                conn = null;
                if (c != null) c.close();
            }
            if (stop) break;
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(backoff * 2, 60_000);
        }
    }

    /** Event line: [user,pid,uid,process,type,component]. Acts only on app starts caused by an activity. */
    private void onAppStart(String line) {
        String s = line.trim();
        if (!s.startsWith("[") || !s.endsWith("]")) return;
        String[] f = s.substring(1, s.length() - 1).split(",");
        if (f.length < 5) return;
        String pkg = f[3].trim();
        String type = f[4].trim();
        if (!type.contains("activity")) return;
        if (!pkg.matches("[A-Za-z0-9._]{1,120}") || pkg.equals(getPackageName())) return;

        Profile p = Profile.load(this, pkg);
        if (!p.isEmpty()) {
            apply(pkg, p);
        } else if (vrGames.contains(pkg)) {
            List<String> cmds = new ArrayList<>(Tweaks.resetCommands(Profile.knownCustomKeys(this)));
            Adb.get(this).run(cmds, (out, err) -> log(pkg, "cleared", err));
        }
    }

    private void apply(String pkg, Profile p) {
        // Set this game's values, and clear only the keys it doesn't use. (Clearing everything first would
        // leave a moment where the game, which is starting up right now, could read an empty value.)
        Set<String> used = new HashSet<>();
        for (Tweaks.Tweak t : Tweaks.ALL) {
            Tweaks.Option o = t.options.get(t.indexOf(p.selections.get(t.id)));
            if (!o.isDefault()) for (String k : t.keys) used.add(k);
        }
        for (String[] kv : p.customProps()) used.add(kv[0]);
        Set<String> clear = new LinkedHashSet<>(Tweaks.managedKeys());
        clear.addAll(Profile.knownCustomKeys(this));
        clear.removeAll(used);
        List<String> cmds = new ArrayList<>(Tweaks.applyCommands(p));
        for (String k : clear) if (Tweaks.safeKey(k)) cmds.add(Tweaks.setprop(k, ""));
        Adb.get(this).run(cmds, (out, err) -> log(pkg, "applied " + p.summary(), err));
    }

    private static void log(String pkg, String what, Exception err) {
        if (err == null) android.util.Log.i("VRTuneAuto", pkg + ": " + what);
        else android.util.Log.w("VRTuneAuto", pkg + ": failed: " + err);
    }

    @Override
    public void onDestroy() {
        stop = true;
        running = false;
        AdbShell c = conn;
        if (c != null) c.close(); // unblocks the stream read
        if (thread != null) thread.interrupt();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
