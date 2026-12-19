package com.chk.agentbrowser;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.text.Layout;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class SettingsConnectionsTest {
    private static final int[] SWITCHES = {R.id.render_switch, R.id.local2_switch, R.id.local3_switch};
    private static final int[] TITLES = {R.id.render_title, R.id.local2_title, R.id.local3_title};
    private static final int[] STATUS = {R.id.mcp_status, R.id.local2_status, R.id.local3_status};
    private static final int[] EXPAND = {R.id.render_expand, R.id.local2_expand, R.id.local3_expand};
    private static final int[] DETAILS = {R.id.render_details, R.id.local2_details, R.id.local3_details};
    private final Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrument.getTargetContext();

    private boolean[] enabled() {
        AgentClient agent = AgentClient.get(app);
        return new boolean[]{agent.isEnabled() && !agent.isDirectMode(),
            Local2Client.get(app).enabled(), Local3Client.get(app).enabled()};
    }

    @Test public void navigatingCardsAndTabsPreservesChannelSettings() {
        boolean[] before = enabled();
        boolean direct = AgentClient.get(app).isDirectMode();
        SettingsActivity activity = (SettingsActivity) instrument.startActivitySync(
            new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            instrument.runOnMainSync(() -> {
                for (int i = 0; i < SWITCHES.length; i++) {
                    Switch toggle = activity.findViewById(SWITCHES[i]);
                    if (i == 0 && direct) {
                        assertFalse(toggle.isShown());
                        continue;
                    }
                    assertTrue(toggle.isShown());
                    assertEquals(before[i], toggle.isChecked());
                    assertEquals(before[i] ? "Activé" : "Désactivé", toggle.getText().toString());
                    View details = activity.findViewById(DETAILS[i]);
                    View expand = activity.findViewById(EXPAND[i]);
                    assertEquals(View.GONE, details.getVisibility());
                    expand.performClick();
                    for (int j = 0; j < DETAILS.length; j++) {
                        assertEquals(i == j ? View.VISIBLE : View.GONE,
                            activity.findViewById(DETAILS[j]).getVisibility());
                    }
                    expand.performClick();
                    assertEquals(View.GONE, details.getVisibility());
                    assertArrayEquals(before, enabled());
                }
                activity.findViewById(R.id.settings_tab_ai).performClick();
                activity.findViewById(R.id.settings_tab_general).performClick();
                assertArrayEquals(before, enabled());
                assertEquals(direct, AgentClient.get(app).isDirectMode());
            });
        } finally {
            instrument.runOnMainSync(activity::finish);
        }
    }

    @Test public void independentControlsAndUncutLabelsAt320dp() {
        instrument.runOnMainSync(() -> {
            // No activity listeners on this copy. Exercising its switches cannot register a relay.
            Context theme = new ContextThemeWrapper(app, R.style.AppTheme);
            View root = LayoutInflater.from(theme).inflate(R.layout.activity_settings, null);
            String[] titles = {"Render", "Local 2", "Local 3"};
            String[] statuses = {"Relais connecté · dernier contact il y a 12 s",
                "Connexion au PC interrompue", "En attente de reconnexion au serveur personnel"};
            for (int i = 0; i < SWITCHES.length; i++) {
                Switch toggle = root.findViewById(SWITCHES[i]);
                toggle.setChecked(false);
                toggle.setText("Désactivé");
                ((TextView) root.findViewById(TITLES[i])).setText(titles[i]);
                ((TextView) root.findViewById(STATUS[i])).setText(statuses[i]);
            }
            for (int id : SWITCHES) {
                Switch toggle = root.findViewById(id);
                toggle.performClick();
                for (int other : SWITCHES) {
                    assertEquals(id == other, ((Switch) root.findViewById(other)).isChecked());
                }
                toggle.performClick();
            }
            float density = theme.getResources().getDisplayMetrics().density;
            root.measure(View.MeasureSpec.makeMeasureSpec(Math.round(320 * density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(Math.round(640 * density), View.MeasureSpec.EXACTLY));
            root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
            for (int id : TITLES) assertUncut(root.findViewById(id));
            for (int id : STATUS) assertUncut(root.findViewById(id));
        });
    }

    private static void assertUncut(TextView label) {
        Layout text = label.getLayout();
        String message = label.getText().toString();
        assertNotNull(message, text);
        int lines = text.getLineCount();
        assertTrue(message, lines > 0);
        assertEquals(message, message.length(), text.getLineEnd(lines - 1));
        assertTrue(message, text.getHeight() <= label.getHeight());
        for (int i = 0; i < lines; i++) assertEquals(message, 0, text.getEllipsisCount(i));
    }
}
