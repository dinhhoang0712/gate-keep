package com.ticketing.audit.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code audit.security.*}: JWT verification keys and the private Identity authority check (the trusted source of the CURRENT role). */
@ConfigurationProperties(prefix = "audit.security")
public class AuditSecurityProperties {
    private String jwkSetUri = "http://localhost:8087/.well-known/jwks.json";
    private String authorityBaseUrl = "http://localhost:8087";
    /** The same private service credential the Ticketing service uses toward Identity's authority endpoint (&gt;= 32 characters). */
    private String authoritySharedSecret = "";
    private int connectTimeoutMs = 1000;
    private int readTimeoutMs = 2000;
    private int maxConcurrentChecks = 32;

    public String getJwkSetUri() { return jwkSetUri; }
    public void setJwkSetUri(String v) { this.jwkSetUri = v; }
    public String getAuthorityBaseUrl() { return authorityBaseUrl; }
    public void setAuthorityBaseUrl(String v) { this.authorityBaseUrl = v; }
    public String getAuthoritySharedSecret() { return authoritySharedSecret; }
    public void setAuthoritySharedSecret(String v) { this.authoritySharedSecret = v; }
    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int v) { this.connectTimeoutMs = v; }
    public int getReadTimeoutMs() { return readTimeoutMs; }
    public void setReadTimeoutMs(int v) { this.readTimeoutMs = v; }
    public int getMaxConcurrentChecks() { return maxConcurrentChecks; }
    public void setMaxConcurrentChecks(int v) { this.maxConcurrentChecks = Math.max(1, v); }
}
