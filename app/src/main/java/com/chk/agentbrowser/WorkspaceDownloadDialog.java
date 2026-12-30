package com.chk.agentbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Activity-owned controls over the app-owned native download queue. */
final class WorkspaceDownloadDialog {
    private final Activity a;
    private final Runnable refresh;
    private final AlertDialog dialog;
    private final EditText url, name, sha;
    private final Button start;
    private final LinearLayout jobs;
    private final Set<String> watching = new HashSet<>();
    private final Runnable tick = this::render;
    private String previousSuggestion = "";

    static void show(Activity a, String category, String folder, Runnable refresh) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new WorkspaceDownloadDialog(a, category, folder == null ? "" : folder, refresh).open();
    }

    private WorkspaceDownloadDialog(Activity owner, String category, String folder, Runnable refresh) {
        a = owner;
        this.refresh = refresh;
        ScrollView scroll = new ScrollView(a);
        LinearLayout form = MobileUi.column(a);
        int pad = MobileUi.dp(a, 20);
        form.setPadding(pad, pad / 2, pad, pad / 2);
        scroll.addView(form);
        boolean writable = !folder.isEmpty() || WorkspaceCategoryView.isContainerCategory(category);
        if (writable) {
            String path = folder.isEmpty() ? WorkspaceCategoryView.storageRoot(category) : folder;
            form.addView(label("Enregistrer dans " + path, true));
        } else {
            form.addView(label("Ouvre un dossier pour y télécharger un fichier.", false));
        }
        url = field("Lien HTTPS direct", InputType.TYPE_TEXT_VARIATION_URI);
        name = field("Nom du fichier avec extension", InputType.TYPE_TEXT_VARIATION_NORMAL);
        sha = field("SHA-256 attendu (facultatif)", InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        url.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                String current = name.getText().toString();
                if (!current.isEmpty() && !current.equals(previousSuggestion)) return;
                String value = s.toString().trim();
                String last = value.length() > 2000 ? null : Uri.parse(value).getLastPathSegment();
                previousSuggestion = last == null ? "" : FileNames.clean(last);
                name.setText(previousSuggestion);
            }
        });
        start = new Button(a);
        start.setText("Télécharger");
        start.setAllCaps(false);
        start.setOnClickListener(v -> submit(category, folder));
        if (writable) {
            form.addView(url);
            form.addView(name);
            form.addView(sha);
            form.addView(label("6 Go maximum. Prévois le double du poids du fichier pour le contrôle temporaire.", false));
            form.addView(start);
        }
        form.addView(label("Transferts de Fichiers", true));
        form.addView(label("Tu peux fermer cette fenêtre. Android poursuit les transferts en arrière-plan.", false));
        jobs = MobileUi.column(a);
        form.addView(jobs);
        dialog = new AgentDialog.Builder(a).setTitle("Téléchargements")
            .setView(scroll).setNegativeButton("Fermer", null).create();
        dialog.setOnDismissListener(d -> WorkspaceCommands.UI.removeCallbacks(tick));
    }

    private void open() {
        BrowserDownloads.recover(a);
        dialog.show();
        render();
    }

    private TextView label(String text, boolean bold) {
        TextView v = new TextView(a);
        v.setText(text);
        v.setTextSize(bold ? 16 : 14);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, MobileUi.dp(a, bold ? 12 : 4), 0, MobileUi.dp(a, 4));
        return v;
    }

    private EditText field(String hint, int variation) {
        EditText v = new EditText(a);
        v.setHint(hint);
        v.setContentDescription(hint);
        v.setSingleLine(true);
        v.setTextSize(15);
        v.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | variation);
        v.setSaveEnabled(false);
        return v;
    }

    private boolean visible() {
        return dialog.isShowing() && !a.isFinishing() && !a.isDestroyed();
    }

    private void submit(String category, String folder) {
        String link = url.getText().toString().trim();
        String filename = name.getText().toString().trim();
        String expected = sha.getText().toString().trim();
        if (!link.startsWith("https://") || !BrowserPolicy.publicUrl(link)) {
            url.setError("Colle le lien HTTPS public du fichier.");
            url.requestFocus();
            return;
        }
        if (filename.isEmpty() || !filename.equals(FileNames.clean(filename))) {
            name.setError("Choisis un nom court, sans barre oblique ni point au début.");
            name.requestFocus();
            return;
        }
        if (!expected.isEmpty() && !expected.matches("[a-fA-F0-9]{64}")) {
            sha.setError("64 caractères hexadécimaux attendus.");
            sha.requestFocus();
            return;
        }
        busy(true);
        String id = UUID.randomUUID().toString();
        Context app = a.getApplicationContext();
        AgentClient.ResultCallback callback = response(id);
        WorkspaceCommands.IO.execute(() -> {
            try {
                String parent = WorkspaceCategoryView.destination(new WorkspaceStore(app), category, folder);
                JSONObject args = new JSONObject().put("operation", "start").put("id", id).put("url", link)
                    .put("workspace_path", WorkspacePaths.child(parent, filename)).put("sha256", expected);
                BrowserDownloads.workspace(app, args, callback);
            } catch (Exception e) {
                callback.finish(false, e.getMessage());
            }
        });
    }

    private void busy(boolean value) {
        url.setEnabled(!value);
        name.setEnabled(!value);
        sha.setEnabled(!value);
        start.setEnabled(!value);
        start.setText(value ? "Préparation…" : "Télécharger");
    }

    private AgentClient.ResultCallback response(String startingId) {
        WeakReference<WorkspaceDownloadDialog> ref = new WeakReference<>(this);
        return (ok, message) -> WorkspaceCommands.UI.post(() -> {
            WorkspaceDownloadDialog owner = ref.get();
            if (owner == null || !owner.visible()) return;
            if (startingId != null) {
                owner.busy(false);
                if (ok) {
                    owner.watching.add(startingId);
                    owner.url.setText("");
                    owner.name.setText("");
                    owner.sha.setText("");
                }
            }
            if (!ok) Toast.makeText(owner.a, message == null ? "Opération impossible." : message, Toast.LENGTH_LONG).show();
            owner.render();
        });
    }

    private void render() {
        WorkspaceCommands.UI.removeCallbacks(tick);
        if (!visible()) return;
        List<JSONObject> active = new ArrayList<>(), recent = new ArrayList<>();
        boolean changed = false;
        for (JSONObject row : DownloadJournal.snapshot()) {
            if (!row.optBoolean("direct_workspace")) continue;
            String id = row.optString("id"), state = row.optString("state");
            if (DownloadJournal.terminal(state)) {
                if (watching.remove(id) && "completed".equals(state)) changed = true;
                recent.add(row);
            } else {
                watching.add(id);
                active.add(row);
            }
        }
        if (changed && refresh != null) refresh.run();
        Collections.sort(active, (x, y) -> Long.compare(y.optLong("created_at"), x.optLong("created_at")));
        Collections.sort(recent, (x, y) -> Long.compare(y.optLong("created_at"), x.optLong("created_at")));
        active.addAll(recent.subList(0, Math.min(3, recent.size())));
        if (active.isEmpty()) {
            if (jobs.getChildCount() == 0) jobs.addView(label("Aucun téléchargement.", false));
        } else {
            for (int i = 0; i < active.size(); i++) {
                View item = jobs.getChildAt(i);
                if (!(item instanceof Job)) {
                    if (item != null) jobs.removeViewAt(i);
                    item = new Job();
                    jobs.addView(item, i);
                }
                ((Job) item).bind(active.get(i));
            }
            while (jobs.getChildCount() > active.size()) jobs.removeViewAt(jobs.getChildCount() - 1);
        }
        WorkspaceCommands.UI.postDelayed(tick, 1000);
    }

    private String size(long bytes) {
        return Formatter.formatShortFileSize(a, Math.max(0, bytes));
    }

    private final class Job extends LinearLayout {
        final TextView title = label("", true), detail = label("", false);
        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        final Button cancel = new Button(a);
        Job() {
            super(a);
            setOrientation(VERTICAL);
            addView(title);
            addView(detail);
            addView(bar);
            cancel.setText("Annuler ce téléchargement");
            cancel.setAllCaps(false);
            addView(cancel);
        }
        void bind(JSONObject row) {
            String id = row.optString("id"), path = row.optString("workspace_path");
            String state = row.optString("state"), phase = row.optString("phase");
            boolean verifying = "verifying".equals(state);
            int pct = row.optInt(verifying ? "check_percent" : "percent", -1);
            title.setText(path);
            bar.setVisibility(DownloadJournal.terminal(state) ? GONE : VISIBLE);
            bar.setIndeterminate(pct < 0);
            if (pct >= 0) bar.setProgress(pct);
            cancel.setVisibility("downloading".equals(state) ? VISIBLE : GONE);
            cancel.setOnClickListener(v -> new AgentDialog.Builder(a)
                .setTitle("Annuler ce téléchargement ?").setMessage(path)
                .setNegativeButton("Continuer", null)
                .setPositiveButton("Annuler le transfert", (d, which) -> BrowserDownloads.cancel(a, id, response(null))).show());
            String suffix = pct < 0 ? "" : " · " + pct + " %";
            String text;
            if (verifying) text = row.optString("check_phase", "Vérification") + suffix;
            else if ("cancelled".equals(state)) text = "Annulé";
            else if ("completed".equals(state)) text = "Importé et vérifié · " + size(row.optLong("size"));
            else if (DownloadJournal.terminal(state)) text = row.optString("reason", "Transfert interrompu.");
            else if ("waiting".equals(phase)) text = row.optString("reason", "En attente du réseau.");
            else if ("running".equals(phase)) {
                long total = row.optLong("bytes_total"), rate = row.optLong("bytes_per_second");
                long seconds = row.optLong("eta_seconds", -1);
                text = size(row.optLong("bytes_received")) + (total > 0 ? " sur " + size(total) : "") + suffix;
                if (rate > 0) text += " · " + size(rate) + "/s";
                if (seconds > 0) text += " · env. " + (seconds < 60 ? seconds + " s" : (seconds + 59) / 60 + " min");
            } else text = "En attente…";
            detail.setText(text);
        }
    }
}
