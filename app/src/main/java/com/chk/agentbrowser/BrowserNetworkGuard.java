package com.chk.agentbrowser;

import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** Reject unsupported .onion requests locally, including frames and subresources. */
final class BrowserNetworkGuard {
    static final String BLOCKED_MESSAGE = "Les domaines .onion ne sont pas pris en charge.";
    private BrowserNetworkGuard() {}

    static WebResourceResponse blockedOnion(String value) {
        if (!BrowserPolicy.onionUrl(value)) return null;
        return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden",
                Collections.emptyMap(),
                new ByteArrayInputStream(BLOCKED_MESSAGE.getBytes(StandardCharsets.UTF_8)));
    }
}
