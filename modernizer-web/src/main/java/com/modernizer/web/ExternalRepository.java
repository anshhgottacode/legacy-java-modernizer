package com.modernizer.web;

import java.util.Locale;
import java.util.regex.Pattern;

/** Syntax-only validation. No network, Git, checkout or repository execution. */
final class ExternalRepository {
    private static final Pattern URL = Pattern.compile(
            "https://github\\.com/([A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?)/([A-Za-z0-9_.-]{1,100})/?");
    private static final Pattern SHA = Pattern.compile("[0-9a-fA-F]{40}");

    private ExternalRepository() {}

    static String canonicalUrl(String value) {
        if (value == null || value.length() > 160) return null;
        var matcher = URL.matcher(value);
        if (!matcher.matches()) return null;
        String name = matcher.group(2).toLowerCase(Locale.ROOT);
        if (name.equals(".") || name.equals("..") || name.endsWith(".git")) return null;
        return "https://github.com/" + matcher.group(1).toLowerCase(Locale.ROOT) + "/" + name;
    }

    static String canonicalSha(String value) {
        if (value == null || !SHA.matcher(value).matches() || value.equals("0".repeat(40))) return null;
        return value.toLowerCase(Locale.ROOT);
    }
}
