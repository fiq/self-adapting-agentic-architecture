package com.dreamthought.saaa.deterministic;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * The tidying a text file gets before candidate identity is taken (CHG-037).
 *
 * <p>Removes only what no reader of the file sees: CRLF becomes LF, trailing spaces and tabs go from
 * each line, and trailing blank lines go from the end. Comments, blank lines between lines, case and
 * order all stay, because the proposer reads the whole file in the next round and any of them can
 * carry intent.
 */
public final class TidyText {
    private TidyText() {}

    /**
     * The tidied bytes of a text file, or empty for a binary one (any NUL byte). Decoded as
     * ISO-8859-1 because it maps every byte to one character, so invalid UTF-8 survives unchanged.
     */
    public static Optional<byte[]> tidiedText(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) return Optional.empty();
        }
        return Optional.of(tidy(new String(bytes, StandardCharsets.ISO_8859_1)).getBytes(StandardCharsets.ISO_8859_1));
    }

    public static String tidy(String text) {
        String lines = text.replace("\r\n", "\n");
        var result = new StringBuilder(lines.length());
        for (int i = 0; i < lines.length(); i++) {
            char value = lines.charAt(i);
            if (value == '\n') trimLineEnd(result);
            result.append(value);
        }
        trimLineEnd(result);
        while (!result.isEmpty() && result.charAt(result.length() - 1) == '\n') {
            result.setLength(result.length() - 1);
        }
        return result.toString();
    }

    private static void trimLineEnd(StringBuilder result) {
        while (!result.isEmpty()) {
            char last = result.charAt(result.length() - 1);
            if (last != ' ' && last != '\t') return;
            result.setLength(result.length() - 1);
        }
    }
}
