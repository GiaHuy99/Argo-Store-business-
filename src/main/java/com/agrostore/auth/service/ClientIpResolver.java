package com.agrostore.auth.service;

import com.agrostore.auth.config.RateLimitProperties;
import com.agrostore.auth.util.ClientIpUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The only trustworthy way to name the caller of a request (security review, known issue 2,
 * point 1).
 *
 * <p>{@code CF-Connecting-IP} and {@code X-Forwarded-For} are honoured <em>only</em> when the
 * immediate peer — {@code request.getRemoteAddr()}, which is the TCP source address and cannot
 * be forged on an established connection — is in the configured trusted-proxy allowlist. With
 * the default (empty) allowlist nothing is trusted and the socket address is used, so a request
 * that invents a header gets no new budget: it keeps charging the counter of the address it
 * actually came from.
 *
 * <p>Entries may be plain addresses ({@code 203.0.113.7}, {@code ::1}) or CIDR blocks
 * ({@code 10.0.0.0/8}, {@code 173.245.48.0/20}, {@code 2400:cb00::/32}) — Cloudflare publishes
 * its egress ranges in exactly that form.
 */
@Component
public class ClientIpResolver {

    private static final Logger log = LoggerFactory.getLogger(ClientIpResolver.class);

    /** Used when the container reports no peer at all (never in a real request). */
    static final String UNKNOWN_IP = "unknown";

    private final List<IpAddressMatcher> trustedProxies;

    public ClientIpResolver(RateLimitProperties properties) {
        this.trustedProxies = properties.trustedProxies().stream()
                .map(String::trim)
                .filter(entry -> !entry.isEmpty())
                .map(ClientIpResolver::matcher)
                .filter(matcher -> matcher != null)
                .toList();
        if (this.trustedProxies.isEmpty()) {
            log.info("client_ip_resolver trusted_proxies=none forwarded_headers=ignored");
        } else {
            log.info("client_ip_resolver trusted_proxies={}", properties.trustedProxies());
        }
    }

    /**
     * @param request the current request
     * @return the client address to charge, never {@code null} and never client-controlled
     *         unless an operator has deliberately trusted the peer
     */
    public String resolve(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request must not be null");
        }
        String peer = request.getRemoteAddr();
        if (peer == null || peer.isBlank()) {
            return UNKNOWN_IP;
        }
        if (!isTrustedProxy(peer)) {
            return peer;
        }
        String forwarded = ClientIpUtil.forwardedClientIp(request);
        return forwarded == null ? peer : forwarded;
    }

    /** @return whether forwarded headers from this peer may be believed */
    public boolean isTrustedProxy(String peer) {
        if (peer == null || peer.isBlank()) {
            return false;
        }
        for (IpAddressMatcher matcher : trustedProxies) {
            if (matches(matcher, peer)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(IpAddressMatcher matcher, String peer) {
        try {
            return matcher.matches(peer);
        } catch (IllegalArgumentException ex) {
            // A peer address the matcher cannot parse (different family, hostname) is not trusted.
            return false;
        }
    }

    private static IpAddressMatcher matcher(String entry) {
        try {
            return new IpAddressMatcher(entry);
        } catch (IllegalArgumentException ex) {
            log.error("trusted_proxy_entry_ignored entry={} reason={}", entry, ex.getMessage());
            return null;
        }
    }
}
