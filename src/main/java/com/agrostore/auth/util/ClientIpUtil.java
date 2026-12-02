package com.agrostore.auth.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Parses the forwarded-for headers Cloudflare (or any reverse proxy) sets, and validates that
 * what they contain is an IP literal — a spoofed hostname is ignored.
 *
 * <p><strong>These values are client-supplied.</strong> Nothing here establishes that they are
 * true, which is exactly how the old blanket per-IP rate limit was defeated: vary
 * {@code CF-Connecting-IP} per request and every request looks like a new visitor. Use
 * {@link com.agrostore.auth.service.ClientIpResolver} instead — it consults these headers only
 * when the immediate peer is a configured trusted proxy and otherwise returns the socket
 * address.
 */
public final class ClientIpUtil {

    public static final String CF_CONNECTING_IP = "CF-Connecting-IP";
    public static final String X_FORWARDED_FOR = "X-Forwarded-For";

    private static final int IPV6_GROUP_COUNT = 8;
    private static final int MAX_IPV6_LENGTH = 45;

    private ClientIpUtil() {
    }

    /**
     * The client address the proxy claims, or {@code null} when no header carries a usable IP
     * literal. {@code CF-Connecting-IP} wins over {@code X-Forwarded-For}; of the latter, the
     * left-most valid entry is taken (the original client, per the convention Cloudflare and
     * nginx follow).
     *
     * @param request the current request, never {@code null}
     * @return the claimed client IP, or {@code null} when neither header carries one
     */
    public static String forwardedClientIp(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request must not be null");
        }
        String cloudflareIp = firstValidIp(request.getHeader(CF_CONNECTING_IP));
        if (cloudflareIp != null) {
            return cloudflareIp;
        }
        return firstValidIp(request.getHeader(X_FORWARDED_FOR));
    }

    private static String firstValidIp(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        for (String token : header.split(",")) {
            String candidate = normalize(token);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static String normalize(String token) {
        String value = unwrapQuotes(token.trim());
        if (value.isEmpty() || hasControlCharacter(value)) {
            return null;
        }
        if (value.charAt(0) == '[') {
            return ipv6InBrackets(value);
        }
        String withoutPort = stripIpv4Port(value);
        if (isIpv4(withoutPort) || isIpv6(withoutPort)) {
            return withoutPort;
        }
        return null;
    }

    private static String unwrapQuotes(String value) {
        if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
            return value.substring(1, value.length() - 1).trim();
        }
        return value;
    }

    private static String ipv6InBrackets(String value) {
        int closing = value.indexOf(']');
        if (closing <= 1) {
            return null;
        }
        String inner = value.substring(1, closing);
        return isIpv6(inner) ? inner : null;
    }

    private static String stripIpv4Port(String value) {
        int colon = value.lastIndexOf(':');
        if (colon <= 0 || value.indexOf(':') != colon) {
            return value;
        }
        String host = value.substring(0, colon);
        String port = value.substring(colon + 1);
        if (isIpv4(host) && isPort(port)) {
            return host;
        }
        return value;
    }

    private static boolean isPort(String value) {
        if (value.isEmpty() || value.length() > 5) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        int port = Integer.parseInt(value);
        return port >= 0 && port <= 65535;
    }

    private static boolean isIpv4(String value) {
        String[] octets = value.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (!isIpv4Octet(octet)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIpv4Octet(String octet) {
        if (octet.isEmpty() || octet.length() > 3) {
            return false;
        }
        if (octet.length() > 1 && octet.charAt(0) == '0') {
            return false;
        }
        for (int i = 0; i < octet.length(); i++) {
            if (!Character.isDigit(octet.charAt(i))) {
                return false;
            }
        }
        return Integer.parseInt(octet) <= 255;
    }

    private static boolean isIpv6(String value) {
        if (value.isEmpty() || value.length() > MAX_IPV6_LENGTH) {
            return false;
        }
        int compressedAt = value.indexOf("::");
        if (compressedAt != value.lastIndexOf("::")) {
            return false;
        }
        String head = compressedAt < 0 ? value : value.substring(0, compressedAt);
        String tail = compressedAt < 0 ? "" : value.substring(compressedAt + 2);
        int headGroups = countGroups(head);
        int tailGroups = countGroups(tail);
        if (headGroups < 0 || tailGroups < 0) {
            return false;
        }
        int total = headGroups + tailGroups;
        return compressedAt < 0 ? total == IPV6_GROUP_COUNT : total < IPV6_GROUP_COUNT;
    }

    private static int countGroups(String part) {
        if (part.isEmpty()) {
            return 0;
        }
        String[] groups = part.split(":", -1);
        int count = 0;
        for (int i = 0; i < groups.length; i++) {
            String group = groups[i];
            if (group.indexOf('.') >= 0) {
                if (i != groups.length - 1 || !isIpv4(group)) {
                    return -1;
                }
                return count + 2;
            }
            if (!isHexGroup(group)) {
                return -1;
            }
            count++;
        }
        return count;
    }

    private static boolean isHexGroup(String group) {
        if (group.isEmpty() || group.length() > 4) {
            return false;
        }
        for (int i = 0; i < group.length(); i++) {
            char character = group.charAt(i);
            boolean hexDigit = (character >= '0' && character <= '9')
                    || (character >= 'a' && character <= 'f')
                    || (character >= 'A' && character <= 'F');
            if (!hexDigit) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasControlCharacter(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
