package com.chk.agentbrowser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Each switch reflects a saved choice. Only fresh transport evidence turns a status green. */
final class SettingsChannels {
    private final SettingsActivity screen;
    private final AgentClient agent;
    private final Local2Client pc;
    private final Local3Client server;
    private final Card render, local2, local3;
    private final Switch direct, permissions;
    private final Runnable askNotifications;
    private boolean binding;
    private String activationError;

    SettingsChannels(SettingsActivity activity, Bundle state, Runnable notifications) {
        screen = activity;
        askNotifications = notifications;
        agent = AgentClient.get(screen);
        pc = Local2Client.get(screen);
        server = Local3Client.get(screen);
        render = new Card(R.id.render_title, R.id.render_switch, R.id.mcp_status,
            R.id.render_expand, R.id.render_arrow, R.id.render_details, state);
        local2 = new Card(R.id.local2_title, R.id.local2_switch, R.id.local2_status,
            R.id.local2_expand, R.id.local2_arrow, R.id.local2_details, state);
        local3 = new Card(R.id.local3_title, R.id.local3_switch, R.id.local3_status,
            R.id.local3_expand, R.id.local3_arrow, R.id.local3_details, state);
        direct = screen.findViewById(R.id.direct_switch);
        permissions = screen.findViewById(R.id.local3_permissions);
        if (state != null) activationError = state.getString("render_error");

        render.toggle.setOnCheckedChangeListener((b, on) -> {
            if (binding || agent.isDirectMode() || agent.registering()) return;
            activationError = null;
            if (on) registerRender();
            else {
                agent.disable();
                channelsChanged();
            }
        });
        direct.setOnCheckedChangeListener((b, on) -> {
            if (binding || !agent.isDirectMode()) return;
            if (on) agent.enableDirect(); else agent.disable();
            channelsChanged();
        });
        screen.findViewById(R.id.mcp_connect).setOnClickListener(v -> {
            if (!agent.isEnabled() || agent.isDirectMode()) return;
            AgentService.ensureRunning(screen);
            agent.reconnect();
            toast("Reconnexion de Render demandée");
        });
        screen.findViewById(R.id.mcp_copy).setOnClickListener(v -> copyAddress());
        screen.findViewById(R.id.mcp_diagnostic).setOnClickListener(v ->
            screen.startActivity(new Intent(screen, DiagnosticActivity.class)));

        local2.toggle.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && pc.url().isEmpty()) {
                refresh();
                editLink(true);
            } else configurePc(pc.url(), on);
        });
        screen.findViewById(R.id.local2_config).setOnClickListener(v -> editLink(pc.enabled()));
        screen.findViewById(R.id.local2_paste).setOnClickListener(v -> {
            ClipData clip = clipboard().getPrimaryClip();
            CharSequence contents = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
            if (TextUtils.isEmpty(contents)) toast("Copie d’abord ton lien MCP.");
            else configurePc(contents.toString(), true);
        });
        screen.findViewById(R.id.local2_reconnect).setOnClickListener(v -> {
            AgentService.ensureRunning(screen);
            pc.reconnect();
            toast("Reconnexion au PC demandée");
        });

        local3.toggle.setOnCheckedChangeListener((b, on) -> {
            if (binding) return;
            if (on && !server.paired()) {
                refresh();
                showPairing();
                return;
            }
            server.setEnabled(on);
            channelsChanged();
        });
        permissions.setOnCheckedChangeListener((b, on) -> {
            if (!binding) server.setPersistentPermissions(on);
        });
        screen.findViewById(R.id.local3_pair).setOnClickListener(v -> showPairing());
        screen.findViewById(R.id.local3_reconnect).setOnClickListener(v -> {
            AgentService.ensureRunning(screen);
            server.reconnect();
            toast("Reconnexion et actualisation demandées");
        });
        refresh();
    }

    private final class Card {
        final Switch toggle;
        final TextView title, status;
        final View expand, arrow, details;
        Card(int name, int control, int summary, int row, int icon, int body, Bundle saved) {
            title = screen.findViewById(name);
            toggle = screen.findViewById(control);
            status = screen.findViewById(summary);
            expand = screen.findViewById(row);
            arrow = screen.findViewById(icon);
            details = screen.findViewById(body);
            // Give the title and switch separate lines when accessibility text is large.
            android.content.res.Configuration config = screen.getResources().getConfiguration();
            if (config.screenWidthDp < 300 || config.screenWidthDp / config.fontScale < 280) {
                LinearLayout header = (LinearLayout) toggle.getParent();
                LinearLayout card = (LinearLayout) header.getParent();
                header.removeView(toggle);
                card.addView(toggle, 1, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            setOpen(saved != null && saved.getBoolean(key()));
            expand.setOnClickListener(v -> {
                setOpen(!open());
                refresh();
            });
        }
        String key() { return "expanded_" + details.getId(); }
        boolean open() { return details.getVisibility() == View.VISIBLE; }
        void setOpen(boolean value) {
            details.setVisibility(value ? View.VISIBLE : View.GONE);
            arrow.setRotation(value ? 180 : 0);
        }
        void bind(boolean enabled, boolean online, String summary, boolean pending) {
            toggle.setChecked(enabled);
            toggle.setEnabled(!pending);
            String label = pending ? "En cours…" : enabled ? "Activé" : "Désactivé";
            if (!TextUtils.equals(toggle.getText(), label)) {
                toggle.setText(label);
                toggle.setContentDescription(title.getText() + ", " + label);
            }
            int color = screen.getColor(pending ? R.color.settings_amber : !enabled ? R.color.settings_muted
                : online ? R.color.settings_mint : R.color.settings_amber);
            if (status.getCurrentTextColor() != color) status.setTextColor(color);
            if (!TextUtils.equals(summary, status.getText())) status.setText(summary);
            String description = title.getText() + ", " + summary
                + (open() ? ". Masquer les détails" : ". Afficher les détails");
            if (!TextUtils.equals(description, expand.getContentDescription()))
                expand.setContentDescription(description);
        }
    }

    void save(Bundle out) {
        for (Card card : new Card[]{render, local2, local3}) out.putBoolean(card.key(), card.open());
        out.putString("render_error", activationError);
    }

    private void visible(int id, boolean show) {
        screen.findViewById(id).setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void text(int id, String value) {
        TextView view = screen.findViewById(id);
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    void refresh() {
        binding = true;
        try {
            ConnectivityManager network = (ConnectivityManager) screen.getSystemService(Context.CONNECTIVITY_SERVICE);
            boolean offline = network != null && network.getActiveNetwork() == null;
            boolean androidDirect = agent.isDirectMode();
            boolean on = agent.isEnabled() && !androidDirect;
            if (on) activationError = null;
            String relay = !on && activationError != null ? activationError : agent.renderSummary();
            render.bind(on, !offline && agent.relayConnected(), on && offline ? "Téléphone hors ligne" : relay,
                agent.registering());
            visible(R.id.render_switch, !androidDirect);
            visible(R.id.direct_switch, androidDirect);
            direct.setChecked(androidDirect && agent.isEnabled());
            visible(R.id.mcp_connect, on);
            visible(R.id.mcp_copy, agent.isEnabled() && !agent.mcpUrl().isEmpty());
            if (render.open()) {
                text(R.id.render_help, androidDirect
                    ? "Le mode direct utilise une adresse Tailscale privée, sans Render. "
                        + (agent.isEnabled() ? agent.connectionStatus() : "Serveur arrêté.")
                    : "Render relie ChatGPT au téléphone par Internet. Le désactiver laisse Local 2 et Local 3 inchangés. Garde ton adresse MCP privée.");
            }

            boolean linked = !pc.url().isEmpty();
            local2.bind(pc.enabled(), !offline && pc.connected(),
                pc.enabled() && linked && offline ? "Téléphone hors ligne" : pc.connectionSummary(), false);
            visible(R.id.local2_reconnect, pc.enabled() && linked);
            if (local2.open()) {
                text(R.id.local2_info, pc.enabled() && linked
                    ? pc.status() + "\nNavigateur · " + agent.local2BrowserSummary()
                    : linked ? "Lien enregistré sur ce téléphone." : "Aucun lien enregistré.");
            }

            String state = server.connectionState();
            String serverStatus;
            switch (state) {
                case "disabled": serverStatus = server.paired() ? "Serveur associé · liaison coupée" : "Serveur à associer"; break;
                case "unpaired": serverStatus = "Association nécessaire"; break;
                case "offline": serverStatus = "Téléphone hors ligne"; break;
                case "reachable": serverStatus = server.isExecuting()
                    ? "Connecté · commande en cours" : "Connecté au serveur personnel"; break;
                default: serverStatus = "En attente de connexion";
            }
            local3.bind(server.enabled(), "reachable".equals(state),
                server.pairing() ? "Association au serveur…" : serverStatus, server.pairing());
            screen.findViewById(R.id.local3_pair).setEnabled(!server.pairing());
            visible(R.id.local3_reconnect, server.enabled() && server.paired());
            permissions.setChecked(server.persistentPermissions());
            if (local3.open()) {
                text(R.id.local3_pair, server.paired() ? "Modifier l’association" : "Associer mon serveur");
                text(R.id.local3_info, server.paired() ? server.diagnostic() : "Aucun serveur associé.");
            }
        } finally {
            binding = false;
        }
    }

    private void channelsChanged() {
        if (agent.isEnabled() || pc.enabled() || server.enabled()) {
            AgentService.ensureRunning(screen);
            askNotifications.run();
        } else screen.stopService(new Intent(screen, AgentService.class));
        refresh();
    }

    private void registerRender() {
        Context app = screen.getApplicationContext();
        agent.enable((ok, message) -> {
            if (ok) AgentService.ensureRunning(app);
            if (screen.isFinishing() || screen.isDestroyed()) return;
            if (ok) askNotifications.run();
            else {
                activationError = message;
                toast(message);
            }
            refresh();
        });
        refresh();
    }

    private ClipboardManager clipboard() {
        return (ClipboardManager) screen.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    private void copyAddress() {
        if (!agent.isEnabled() || agent.mcpUrl().isEmpty()) return;
        clipboard().setPrimaryClip(ClipData.newPlainText("Adresse MCP personnelle", agent.mcpUrl()));
        toast(agent.isDirectMode() ? "Adresse Tailscale privée copiée. Un accès HTTPS public reste nécessaire pour ChatGPT."
            : "Adresse MCP copiée. Garde-la privée.");
    }

    private void configurePc(String url, boolean on) {
        try {
            if (url.trim().isEmpty() && (on || !pc.url().isEmpty()))
                throw new IllegalArgumentException("Saisis un lien MCP valide.");
            pc.configure(url, on);
            channelsChanged();
        } catch (IllegalArgumentException error) {
            refresh();
            toast(error.getMessage());
        }
    }

    private EditText field(String hint, boolean secret) {
        EditText field = new EditText(screen);
        field.setSingleLine(true);
        field.setSaveEnabled(false);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (secret
            ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_URI));
        return field;
    }

    private void editLink(boolean activate) {
        EditText link = field("Lien MCP du PC", true);
        link.setText(pc.url());
        new AgentDialog.Builder(screen).setTitle("Lien de Local 2")
            .setMessage("Colle le lien MCP ChatGPT, Supabase ou celui de ton PC.")
            .setView(link).setNegativeButton("Annuler", null)
            .setPositiveButton(activate ? "Enregistrer et activer" : "Enregistrer",
                (dialog, which) -> configurePc(link.getText().toString(), activate)).show();
    }

    private void showPairing() {
        LinearLayout fields = new LinearLayout(screen);
        int padding = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        fields.setPadding(padding, 0, padding, 0);
        fields.setOrientation(LinearLayout.VERTICAL);
        EditText endpoint = field("https://ton-serveur/mcp", false);
        endpoint.setText(server.serverUrl());
        EditText invite = field("Invitation à usage unique", true);
        fields.addView(endpoint);
        fields.addView(invite);
        new AgentDialog.Builder(screen).setTitle("Associer Local 3")
            .setMessage("Indique l’adresse HTTPS de ton serveur et l’invitation app_invite créée dans ChatGPT.")
            .setView(fields).setNegativeButton("Annuler", null)
            .setPositiveButton("Associer et activer", (dialog, which) -> {
                String code = invite.getText().toString();
                if (!Local3Client.validInvitation(code)) {
                    toast("Invitation invalide. Crée une invitation avec app_invite dans Local 3.");
                    return;
                }
                try {
                    String target = Local3Client.normalizeUrl(endpoint.getText().toString());
                    if (server.paired() && !target.equals(server.serverUrl())) {
                        new AgentDialog.Builder(screen).setTitle("Changer de serveur ?")
                            .setMessage("L’association actuelle et les résultats en attente seront effacés, même si la nouvelle invitation a expiré.")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Changer", (d, w) -> pair(target, code)).show();
                    } else pair(target, code);
                } catch (IllegalArgumentException error) { toast(error.getMessage()); }
            }).show();
    }

    private void pair(String endpoint, String invite) {
        try {
            server.configureBase(endpoint);
            toast("Association en cours…");
            server.pair(invite, (ok, message) -> {
                if (screen.isFinishing() || screen.isDestroyed()) return;
                channelsChanged();
                toast(message);
            });
            refresh();
        } catch (IllegalArgumentException | IllegalStateException error) { toast(error.getMessage()); }
    }

    private void toast(String message) {
        Toast.makeText(screen, message, Toast.LENGTH_LONG).show();
    }
}
