package com.chk.agentbrowser;
import java.io.IOException;
public final class PdfCursorChecks {
    public static void main(String[] args) throws Exception {
        long offset = 0;
        int blocks = 0;
        for (int page : new int[]{1, 9, 17}) {
            StringBuilder sample = new StringBuilder();
            for (int i = 0; i < 11999; i++) sample.append('x');
            String original = sample.append("🐎").append(sample.toString()).append(" FIN").toString();
            StringBuilder joined = new StringBuilder();
            int nextPage = page == 17 ? -1 : page + 8;
            do {
                PdfCursor cursor = new PdfCursor(offset);
                if (cursor.page != page || cursor.position != joined.length()) throw new AssertionError();
                int end = PdfCursor.textEnd(original, cursor.position, 12000);
                if (Character.isHighSurrogate(original.charAt(end - 1))) throw new AssertionError();
                joined.append(original, cursor.position, end);
                offset = cursor.next(end < original.length() ? end : -1, nextPage);
                if (++blocks > 9) throw new AssertionError();
            } while (joined.length() < original.length());
            if (!original.contentEquals(joined)) throw new AssertionError();
        }
        if (offset != -1 || blocks != 9) throw new AssertionError();
        for (long invalid : new long[]{-1L, 1L << 31, 1L << 53, Long.MAX_VALUE}) {
            try { new PdfCursor(invalid); throw new AssertionError(); }
            catch (IOException expected) { }
        }
        try { new PdfCursor(12).next(12, 9); throw new AssertionError(); }
        catch (IOException expected) { }
        System.out.println("PDF cursor: pages 1-17, UTF-16 boundaries and invalid cursors OK");
    }
}
