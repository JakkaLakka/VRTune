package com.vrtune.optimizer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Library screen: pick a game to optimize. */
public class MainActivity extends Activity {
    private final List<Games.Game> all = new ArrayList<>();
    private final List<Games.Game> shown = new ArrayList<>();
    private GameAdapter adapter;
    private EditText search;
    private CheckBox vrOnly;
    private TextView empty;
    private Ui.StatusBar status;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 24);
        root.setPadding(pad, pad, pad, Ui.dp(this, 12));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.text(this, "VRTune", 30, R.color.text, true));
        titles.addView(Ui.text(this, "Per-game resolution, refresh rate, foveation and clock tuning for Quest  ·  v"
                + Updater.currentVersion(this), 14, R.color.text_dim, false));
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button reset = Ui.button(this, "Reset all", false);
        reset.setOnClickListener(v -> confirmResetAll());
        Button port = Ui.button(this, "Port", false);
        port.setOnClickListener(v -> Ui.askPort(this, Adb.get(this)));
        Button profiles = Ui.button(this, "Profiles", false);
        profiles.setOnClickListener(v -> showProfilesMenu());
        Button updates = Ui.button(this, "Updates", false);
        updates.setOnClickListener(v -> checkForUpdates(true));
        header.addView(profiles, Ui.wrap(this, 10));
        header.addView(updates, Ui.wrap(this, 10));
        header.addView(reset, Ui.wrap(this, 10));
        header.addView(port);
        root.addView(header);

        status = new Ui.StatusBar(this);
        root.addView(status.view, Ui.matchWidth(this, 16));

        // Search + filter
        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        search = new EditText(this);
        search.setHint("Search games…");
        search.setSingleLine(true);
        search.setTextColor(Ui.color(this, R.color.text));
        search.setHintTextColor(Ui.color(this, R.color.text_dim));
        search.setBackgroundResource(R.drawable.field);
        int fp = Ui.dp(this, 14);
        search.setPadding(fp, fp, fp, fp);
        filters.addView(search, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        vrOnly = new CheckBox(this);
        vrOnly.setText("VR games only");
        vrOnly.setTextColor(Ui.color(this, R.color.text));
        vrOnly.setChecked(prefs.getBoolean("vr_only", true));
        LinearLayout.LayoutParams cbp = Ui.wrap(this, 0);
        cbp.setMarginStart(Ui.dp(this, 16));
        filters.addView(vrOnly, cbp);
        CheckBox autoApply = new CheckBox(this);
        autoApply.setText("Auto-apply from Quest library");
        autoApply.setTextColor(Ui.color(this, R.color.text));
        autoApply.setChecked(AutoApply.isEnabled(this));
        autoApply.setOnCheckedChangeListener((v, on) -> {
            AutoApply.setEnabled(this, on);
            if (on && !prefs.getBoolean("seen_auto_apply", false)) {
                prefs.edit().putBoolean("seen_auto_apply", true).apply();
                Ui.info(this, "Auto-apply is on",
                        "When you open a tuned game from the normal Quest library, VRTune now sets that game's saved "
                                + "settings as it starts. Opening an untuned VR game clears them, so tuning never carries "
                                + "over between games.\n\n"
                                + "It only wakes up when an app starts, so it uses almost nothing, and you'll see a "
                                + "\"VRTune · Auto-apply is on\" notification while it's on.\n\n"
                                + "Apply & Launch is still the surest way: a few games read their settings very early, "
                                + "before Auto-apply can set them.");
            }
        });
        LinearLayout.LayoutParams ap = Ui.wrap(this, 0);
        ap.setMarginStart(Ui.dp(this, 16));
        filters.addView(autoApply, ap);
        root.addView(filters, Ui.matchWidth(this, 16));

        // Grid
        GridView grid = new GridView(this);
        grid.setColumnWidth(Ui.dp(this, 190));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(Ui.dp(this, 14));
        grid.setVerticalSpacing(Ui.dp(this, 14));
        grid.setSelector(android.R.color.transparent);
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        adapter = new GameAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> {
            Games.Game g = shown.get(pos);
            startActivity(new Intent(this, GameActivity.class).putExtra("pkg", g.pkg));
        });
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        gp.topMargin = Ui.dp(this, 16);
        empty = Ui.text(this, "Loading your library…", 16, R.color.text_dim, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(this, 40), 0, 0);
        root.addView(empty, Ui.matchWidth(this, 0));
        root.addView(grid, gp);

        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable s) { filter(); }
        });
        vrOnly.setOnCheckedChangeListener((v, c) -> {
            prefs.edit().putBoolean("vr_only", c).apply();
            filter();
        });

        loadGames();
        AutoApply.start(this); // resumes Auto-apply if it's on (e.g. after an update)
        if (!prefs.getBoolean("seen_help", false)) {
            prefs.edit().putBoolean("seen_help", true).apply();
            Ui.showSetupHelp(this);
        } else if (Updater.autoCheckDue(this)) {
            checkForUpdates(false);
        }
    }

    /** manual = user tapped "Updates" (show "up to date"/errors); otherwise stay quiet unless there's a new version. */
    private void checkForUpdates(boolean manual) {
        if (manual) Toast.makeText(this, "Checking for updates…", Toast.LENGTH_SHORT).show();
        Updater.check(this, (newer, error) -> {
            if (isFinishing()) return;
            if (newer == null) {
                if (manual) Toast.makeText(this, error != null
                        ? "Couldn't check for updates: " + error
                        : "You're on the latest version (v" + Updater.currentVersion(this) + ").", Toast.LENGTH_LONG).show();
                return;
            }
            String notes = newer.notes == null ? "" : newer.notes.trim();
            if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Update available: " + newer.tag)
                    .setMessage("You have v" + Updater.currentVersion(this) + ". Your game profiles are kept when you update."
                            + (notes.isEmpty() ? "" : "\n\n" + notes))
                    .setPositiveButton("Download & install", (d, w) -> Updater.downloadAndInstall(this, newer))
                    .setNeutralButton("Open page", (d, w) -> Updater.openReleasePage(this))
                    .setNegativeButton("Later", null)
                    .show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Adb adb = Adb.get(this);
        adb.addListener(status);
        if (adb.state() == Adb.State.DISCONNECTED) adb.connect((ok, e) -> { });
        adapter.notifyDataSetChanged(); // refresh "tuned" summaries
    }

    @Override
    protected void onPause() {
        super.onPause();
        Adb.get(this).removeListener(status);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Backgrounded and not recording: drop the connection so VRTune uses nothing until reopened.
        if (!PerfMonitor.active) Adb.get(this).goIdle();
    }

    private void loadGames() {
        Context app = getApplicationContext();
        new Thread(() -> {
            List<Games.Game> list = Games.scan(app);
            runOnUiThread(() -> {
                all.clear();
                all.addAll(list);
                filter();
            });
        }, "scan").start();
    }

    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Games.Game g : all) {
            if (vrOnly.isChecked() && !g.vr) continue;
            if (!q.isEmpty() && !g.name.toLowerCase(Locale.ROOT).contains(q) && !g.pkg.contains(q)) continue;
            shown.add(g);
        }
        adapter.notifyDataSetChanged();
        if (shown.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            empty.setText(all.isEmpty() ? "No games found yet." :
                    vrOnly.isChecked() ? "No VR games match. Untick \"VR games only\" to see every app." : "Nothing matches your search.");
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    private void showProfilesMenu() {
        String[] items = {"Back up all my settings (make a code)", "Restore from a code"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Profiles")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        String code = Profiles.backupCode(this);
                        if (code.isEmpty()) {
                            Toast.makeText(this, "No saved settings to back up yet.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        Ui.showCode(this, "Backup code",
                                "This code holds all your game settings. Copy it somewhere safe, or send it to a friend. "
                                        + "Paste it into \"Restore\" to bring them back.", code);
                    } else {
                        Ui.askCode(this, "Restore settings",
                                "Paste a VRTune backup or shared-settings code. Your existing profiles for other games are kept.",
                                code -> {
                                    Profiles.Result r = Profiles.restore(this, code);
                                    Toast.makeText(this, r.error != null ? r.error
                                            : "Restored " + r.imported + " game" + (r.imported == 1 ? "" : "s") + ".",
                                            Toast.LENGTH_LONG).show();
                                    if (r.imported > 0) { all.clear(); loadGames(); }
                                });
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void confirmResetAll() {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Reset all tweaks?")
                .setMessage("Clears every setting VRTune has applied, so all games use their own defaults again. Your saved profiles are kept.")
                .setPositiveButton("Reset", (d, w) -> Adb.get(this).run(Tweaks.resetCommands(Profile.knownCustomKeys(this)),
                        (out, e) -> Toast.makeText(this, e == null ? "All tweaks cleared" : Adb.friendly(e), Toast.LENGTH_LONG).show()))
                .setNegativeButton("Cancel", null).show();
    }

    private final class GameAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                Context c = MainActivity.this;
                LinearLayout cell = Ui.card(c);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                h = new Holder();
                h.icon = new ImageView(c);
                int s = Ui.dp(c, 84);
                cell.addView(h.icon, new LinearLayout.LayoutParams(s, s));
                h.name = Ui.text(c, "", 15, R.color.text, true);
                h.name.setGravity(Gravity.CENTER);
                h.name.setMaxLines(2);
                cell.addView(h.name, Ui.matchWidth(c, 10));
                h.sub = Ui.text(c, "", 12, R.color.text_dim, false);
                h.sub.setGravity(Gravity.CENTER);
                h.sub.setMaxLines(2);
                cell.addView(h.sub, Ui.matchWidth(c, 4));
                cell.setTag(h);
                convert = cell;
            } else {
                h = (Holder) convert.getTag();
            }
            Games.Game g = shown.get(pos);
            if (g.icon != null) h.icon.setImageDrawable(g.icon);
            else h.icon.setImageResource(R.mipmap.ic_launcher);
            h.name.setText(g.name);
            String summary = Profile.load(MainActivity.this, g.pkg).summary();
            if (summary.isEmpty()) {
                h.sub.setText(g.vr ? "VR · not tuned" : "2D app · not tuned");
                h.sub.setTextColor(Ui.color(MainActivity.this, R.color.text_dim));
            } else {
                h.sub.setText(summary);
                h.sub.setTextColor(Ui.color(MainActivity.this, R.color.accent));
            }
            return convert;
        }
    }

    private static final class Holder {
        ImageView icon;
        TextView name, sub;
    }
}
