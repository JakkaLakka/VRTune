package com.vrtune.optimizer;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;

/**
 * Backup, restore and sharing of game profiles.
 *
 * A profile lives in the "profiles" SharedPreferences as one JSON string per package. Here we bundle
 * them into a text code (so a whole backup, or one game's settings, can be copied and pasted or sent
 * to a friend) and read such a code back. Everything is validated on import, so a bad or hostile code
 * can only ever set the same safe properties the rest of the app allows.
 */
final class Profiles {
    private static final String PREFIX = "VRTUNE1:"; // version tag on every code

    private Profiles() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("profiles", Context.MODE_PRIVATE);
    }

    /** A code holding every saved profile. */
    static String backupCode(Context c) {
        try {
            JSONObject all = new JSONObject();
            for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
                Object v = e.getValue();
                if (v instanceof String) all.put(e.getKey(), new JSONObject((String) v));
            }
            JSONObject root = new JSONObject().put("profiles", all);
            return encode(root);
        } catch (Exception e) {
            return "";
        }
    }

    /** A code holding one game's profile. */
    static String shareCode(Context c, String pkg) {
        try {
            String json = prefs(c).getString(pkg, null);
            if (json == null) return "";
            JSONObject one = new JSONObject().put(pkg, new JSONObject(json));
            JSONObject root = new JSONObject().put("profiles", one);
            return encode(root);
        } catch (Exception e) {
            return "";
        }
    }

    static final class Result {
        int imported;
        String error;
        String firstPkg; // handy for "share one game" so the caller can open it
    }

    /** Reads a backup or share code and saves the profiles it contains. */
    static Result restore(Context c, String code) {
        Result r = new Result();
        try {
            String trimmed = code.trim();
            if (!trimmed.startsWith(PREFIX)) {
                r.error = "That doesn't look like a VRTune code.";
                return r;
            }
            JSONObject root = decode(trimmed);
            JSONObject profs = root.optJSONObject("profiles");
            if (profs == null || profs.length() == 0) {
                r.error = "The code had no profiles in it.";
                return r;
            }
            SharedPreferences.Editor ed = prefs(c).edit();
            Iterator<String> it = profs.keys();
            while (it.hasNext()) {
                String pkg = it.next();
                if (!Tweaks.safeKey(pkg) && !pkg.matches("[A-Za-z0-9._]{1,120}")) continue;
                JSONObject p = profs.optJSONObject(pkg);
                if (p == null) continue;
                JSONObject clean = sanitize(p);
                ed.putString(pkg, clean.toString());
                if (r.firstPkg == null) r.firstPkg = pkg;
                r.imported++;
            }
            ed.apply();
            if (r.imported == 0) r.error = "No valid profiles were found in the code.";
        } catch (Exception e) {
            r.error = "The code couldn't be read. Copy the whole thing and try again.";
        }
        return r;
    }

    /** Keep only the fields a profile is allowed to have, dropping anything unexpected. */
    private static JSONObject sanitize(JSONObject p) throws Exception {
        JSONObject out = new JSONObject();
        JSONObject sel = p.optJSONObject("sel");
        JSONObject cleanSel = new JSONObject();
        if (sel != null) {
            Iterator<String> it = sel.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (Tweaks.byId(k) != null) cleanSel.put(k, String.valueOf(sel.getString(k)));
            }
        }
        out.put("sel", cleanSel);
        out.put("custom", p.optString("custom", ""));
        return out;
    }

    private static String encode(JSONObject root) {
        byte[] raw = root.toString().getBytes(StandardCharsets.UTF_8);
        return PREFIX + Base64.encodeToString(raw, Base64.NO_WRAP);
    }

    private static JSONObject decode(String code) throws Exception {
        byte[] raw = Base64.decode(code.substring(PREFIX.length()), Base64.DEFAULT);
        return new JSONObject(new String(raw, StandardCharsets.UTF_8));
    }
}
