package com.chk.agentbrowser;

import java.io.IOException;

/** Offset-only clients can follow a PDF without rescanning all previous pages.
 * Low 32 bits: UTF-16 position in this block. Upper bits: first page minus one.
 * Cursor 0 starts the document, -1 is EOF. Fits an exact JSON/JS integer. */
final class PdfCursor {
    private static final long MAX = (1L << 53) - 1;
    final int page, position;

    PdfCursor(long cursor) throws IOException {
        if (cursor < 0 || cursor > MAX || (int) cursor < 0)
            throw new IOException("Curseur PDF invalide. Recommencer à zéro.");
        page = 1 + (int) (cursor >>> 32);
        position = (int) cursor;
    }

    long next(int nextPosition, int nextPage) throws IOException {
        if (nextPosition < 0 && nextPage < 0) return -1;
        if (nextPosition >= 0 ? nextPosition <= position : nextPage <= page)
            throw new IOException("Lecture PDF sans progression.");
        long next = nextPosition >= 0 ? (((long) page - 1) << 32) + nextPosition
                                     : ((long) nextPage - 1) << 32;
        if (next > MAX) throw new IOException("Limite de pagination PDF dépassée.");
        return next;
    }

    static int textEnd(String text, int start, int limit) {
        int end = start + Math.min(limit, text.length() - start);
        if (end < text.length() && end > start && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) end--;
        return end;
    }
}
