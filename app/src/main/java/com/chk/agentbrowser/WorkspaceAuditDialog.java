package com.chk.agentbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only analysis with the same scope and pagination as files_audit. */
final class WorkspaceAuditDialog {
    private static final String[] KEYS = {"large", "duplicates", "folders", "empty"};
    private static final String[] LABELS = {"Fichiers", "Doublons", "Dossiers", "Dossiers vides"};
    private static final ExecutorService REQUESTS = Executors.newSingleThreadExecutor();
    private final Activity a;
    private final Context app;
    private final String folder, id = "ui-" + UUID.randomUUID();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AlertDialog dialog;
    private final Button[] tabs = new Button[KEYS.length];
    private final ArrayDeque<Integer> history = new ArrayDeque<>();
    private final LinearLayout rows, filters;
    private final ScrollView scroll;
    private final TextView summary, detail, note;
    private final ProgressBar bar;
    private int tab, offset, generation;
    private boolean closed, finished;

    static void show(Activity a, String folder) {
        if (!a.isFinishing() && !a.isDestroyed())
            new WorkspaceAuditDialog(a, folder == null ? "" : folder).open();
    }

    private WorkspaceAuditDialog(Activity owner, String folder) {
        a = owner;
        app = a.getApplicationContext();
        this.folder = folder;
        scroll = new ScrollView(a);
        LinearLayout content = MobileUi.column(a);
        content.setPadding(dp(14), dp(6), dp(14), dp(8));
        scroll.addView(content);
        content.addView(text(folder.isEmpty() ? "Tous les fichiers CHK" : folder, 14, false));
        summary = text("Inventaire en cours…", 18, true);
        detail = text("", 14, false);
        content.addView(summary);
        content.addView(detail);
        bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        content.addView(bar);
        note = text("Aucun fichier ne sera supprimé.", 14, false);
        content.addView(note);
        filters = MobileUi.column(a);
        filters.setVisibility(View.GONE);
        content.addView(filters);
        for (int i = 0; i < KEYS.length; i += 2) {
            LinearLayout pair = new LinearLayout(a);
            filters.addView(pair);
            for (int j = i; j < i + 2; j++) {
                final int choice = j;
                tabs[j] = button(LABELS[j]);
                tabs[j].setOnClickListener(v -> {
                    if (tab == choice) return;
                    tab = choice;
                    history.clear();
                    offset = 0;
                    request("status");
                });
                pair.addView(tabs[j], weight());
            }
        }
        rows = MobileUi.column(a);
        content.addView(rows);
        dialog = new AgentDialog.Builder(a).setTitle("Analyse du stockage").setView(scroll)
            .setNegativeButton("Annuler l’analyse", null).create();
        dialog.setOnDismissListener(d -> stop());
    }

    private void open() {
        dialog.show();
        request("start");
    }

    private void stop() {
        if (closed) return;
        closed = true;
        ui.removeCallbacksAndMessages(null);
        if (!finished) {
            final Context context = app;
            final String job = id;
            REQUESTS.execute(() -> {
                try { WorkspaceAudit.command(context, new JSONObject().put("operation", "cancel").put("id", job)); }
                catch (Exception ignored) { /* Job already gone or did not start. */ }
            });
        }
    }

    private void request(String operation) {
        if (closed) return;
        if (a.isFinishing() || a.isDestroyed() || !dialog.isShowing()) { stop(); return; }
        int token = ++generation;
        int view = tab, start = offset;
        if (finished) rows.removeAllViews();
        REQUESTS.execute(() -> {
            try {
                JSONObject result = WorkspaceAudit.command(app, new JSONObject().put("operation", operation)
                    .put("id", id).put("folder", folder).put("min_bytes", 0).put("duplicates", true)
                    .put("view", KEYS[view]).put("offset", start).put("limit", 10));
                ui.post(() -> {
                    if (closed || token != generation) return;
                    if (a.isDestroyed() || a.isFinishing()) { stop(); return; }
                    try { render(result); }
                    catch (Exception e) { failure("Résultat indisponible."); }
                });
            } catch (Exception e) {
                ui.post(() -> { if (!closed && token == generation) failure(e.getMessage()); });
            }
        });
    }

    private void failure(String message) {
        summary.setText("Analyse interrompue");
        detail.setText(message);
        bar.setVisibility(View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Fermer");
    }

    private void render(JSONObject result) throws Exception {
        JSONObject counts = result.getJSONObject("counts");
        String state = result.getString("state");
        summary.setText(counts.getInt("files") + " fichier(s) · " + size(result.getLong("bytes")));
        if ("scanning".equals(state) || "hashing".equals(state)) {
            int progress = result.optInt("progress", -1);
            bar.setIndeterminate(progress < 0);
            if (progress >= 0) bar.setProgress(progress);
            detail.setText("hashing".equals(state) ? "Comparaison des contenus · "
                + size(result.optLong("hash_bytes")) + " sur " + size(result.optLong("hash_total_bytes"))
                : "Inventaire des dossiers…");
            ui.postDelayed(() -> request("status"), 600);
            return;
        }
        finished = true;
        bar.setVisibility(View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Fermer");
        if (!"completed".equals(state)) { failure(result.optString("error", "Analyse annulée.")); return; }
        detail.setText(counts.getInt("duplicates") + " copie(s) identique(s) · "
            + size(result.getLong("duplicate_bytes")) + " en double");
        String warning = result.optBoolean("truncated") ? "Limite de 10 000 entrées atteinte. " : "";
        if (result.optInt("skipped") > 0) warning += result.optInt("skipped") + " élément(s) ignoré(s). ";
        note.setText(warning + "Aucun fichier supprimé.");
        filters.setVisibility(View.VISIBLE);
        for (int i = 0; i < tabs.length; i++) tabs[i].setEnabled(i != tab);
        JSONArray items = result.getJSONArray("items");
        int next = result.getInt("next_offset");
        rows.removeAllViews();
        rows.addView(text(items.length() == 0 ? "Aucun résultat" :
            (offset + 1) + " à " + (offset + items.length()) + " sur " + result.getInt("total"), 14, false));
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            String path = item.getString("path");
            if (item.has("same_as")) path += "\nIdentique à\n" + item.getString("same_as");
            if (tab != 3) rows.addView(text(size(item.getLong("size")), 15, true));
            TextView address = text(path, 14, false);
            address.setTextIsSelectable(true);
            rows.addView(address);
        }
        if (!history.isEmpty() || next >= 0) {
            LinearLayout pager = new LinearLayout(a);
            rows.addView(pager);
            if (!history.isEmpty()) {
                Button previous = button("Précédent");
                previous.setOnClickListener(v -> { if (!history.isEmpty()) { offset = history.pop(); request("status"); } });
                pager.addView(previous, weight());
            }
            if (next >= 0) {
                Button following = button("Suivant");
                following.setOnClickListener(v -> { history.push(offset); offset = next; request("status"); });
                pager.addView(following, weight());
            }
        }
        scroll.scrollTo(0, 0);
    }

    private String size(long n) { return Formatter.formatShortFileSize(a, n); }
    private int dp(int value) { return MobileUi.dp(a, value); }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private TextView text(String value, int sp, boolean bold) {
        TextView v = new TextView(a);
        v.setText(value);
        v.setTextSize(sp);
        v.setPadding(dp(6), dp(5), dp(6), dp(5));
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private Button button(String value) {
        Button b = new Button(a);
        b.setAllCaps(false);
        b.setText(value);
        b.setTextSize(14);
        b.setMinHeight(dp(48));
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        return b;
    }
}
