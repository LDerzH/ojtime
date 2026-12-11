package com.ojtime.web.cloud;

import java.net.URI;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AuditLinkPolicy {
    private static final Set<String> SITE_HOSTS = Set.of("ojtime.com", "www.ojtime.com");
    private static final Pattern LINK = Pattern.compile(
            "(?i)(?:https?://|(?<![:\\w/])//|(?<![\\p{L}\\p{N}_.@-])(?:www\\.|ojtime\\.com(?=[/:?#\\s)\\]>,.，。；！、]|$))"
            + "|(?<=\\]\\()/(?![/\\\\]))[^\\s<>\"')\\]}，。；！、]*");

    private AuditLinkPolicy() {}

    record Sample(String text, boolean externalLink) {}

    static Sample prepare(String text, String siteBaseUrl) {
        URI configured = uri(siteBaseUrl);
        Matcher links = LINK.matcher(text);
        StringBuilder sample = new StringBuilder(text.length());
        boolean externalLink = false;
        while (links.find()) {
            String link = links.group();
            if (isInternal(link, configured)) {
                links.appendReplacement(sample, " ");
            } else {
                externalLink = true;
            }
        }
        links.appendTail(sample);
        return new Sample(sample.toString(), externalLink);
    }

    private static boolean isInternal(String link, URI configured) {
        if (link.startsWith("/") && !link.startsWith("//")) {
            return !link.contains("\\");
        }
        URI target = uri(link.startsWith("//") ? "https:" + link
                : link.contains("://") ? link : "https://" + link);
        if (target == null || target.getHost() == null || target.getRawUserInfo() != null) return false;
        String host = target.getHost().toLowerCase(java.util.Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return (SITE_HOSTS.contains(host) && defaultPort(target))
                || (configured != null && host.equalsIgnoreCase(configured.getHost())
                    && (target.getPort() == configured.getPort() || (defaultPort(target) && defaultPort(configured))));
    }

    private static boolean defaultPort(URI uri) {
        return uri.getPort() == -1 || uri.getPort() == ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    private static URI uri(String value) {
        try {
            return value == null ? null : URI.create(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
