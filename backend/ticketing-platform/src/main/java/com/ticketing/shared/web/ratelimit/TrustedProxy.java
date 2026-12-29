package com.ticketing.shared.web.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.function.Function;

/**
 * The one reverse proxy whose {@code X-Forwarded-For} is believed, identified by host name (the compose service of NGINX).
 * A caller that reaches the published backend port directly is not that host, so it cannot choose its own rate-limit bucket.
 */
public final class TrustedProxy {

    private static final long CACHE_MILLIS = 10_000;

    private final String host;
    private final Function<String, String[]> resolver;
    private volatile String[] addresses = new String[0];
    private volatile long resolvedAt;

    public TrustedProxy(String host) {
        this(host, TrustedProxy::lookup);
    }

    TrustedProxy(String host, Function<String, String[]> resolver) {
        this.host = host == null ? "" : host.trim();
        this.resolver = resolver;
    }

    /** The client address: the forwarded one only when the direct peer is the trusted proxy. */
    public String clientIp(String remoteAddr, String forwardedFor) {
        if (forwardedFor == null || forwardedFor.isBlank() || !isProxy(remoteAddr)) {
            return remoteAddr;
        }
        // NGINX replaces the header with a single address; with an appending chain the last entry is the one it wrote.
        String[] hops = forwardedFor.split(",");
        return hops[hops.length - 1].trim();
    }

    private boolean isProxy(String remoteAddr) {
        if (host.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - resolvedAt >= CACHE_MILLIS) {
            addresses = resolver.apply(host); // the proxy gets a new address when its container is recreated
            resolvedAt = now;
        }
        return Arrays.asList(addresses).contains(remoteAddr);
    }

    private static String[] lookup(String host) {
        try {
            return Arrays.stream(InetAddress.getAllByName(host)).map(InetAddress::getHostAddress).toArray(String[]::new);
        } catch (UnknownHostException e) {
            return new String[0]; // unknown proxy: trust nobody
        }
    }
}
