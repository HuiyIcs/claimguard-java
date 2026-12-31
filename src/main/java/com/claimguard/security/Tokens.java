package com.claimguard.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;

@Component
public class Tokens {
    private final Algorithm algorithm;
    private final JWTVerifier verifier;

    private final Directory directory;

    public Tokens(Directory directory) {
        this.directory=directory;
        // Single-instance demo. A restart intentionally invalidates all sessions.
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        algorithm = Algorithm.HMAC256(secret);
        verifier = JWT.require(algorithm).withIssuer("claimguard").withAudience("workspace")
                .withClaimPresence("exp").build();
    }

    public String issue(Directory.Profile p) {
        Instant now = Instant.now();
        return JWT.create().withIssuer("claimguard").withAudience("workspace")
                .withSubject(p.id()).withClaim("role", p.role()).withClaim("rev",p.revision())
                .withIssuedAt(now).withExpiresAt(now.plusSeconds(7200)).sign(algorithm);
    }

    UsernamePasswordAuthenticationToken authenticate(String token) {
        var jwt = verifier.verify(token);
        var current = directory.find(jwt.getSubject());
        if (current == null || !current.active() || !current.role().equals(jwt.getClaim("role").asString())
                || !Integer.valueOf(current.revision()).equals(jwt.getClaim("rev").asInt())) {
            throw new com.auth0.jwt.exceptions.JWTVerificationException("account changed");
        }
        return UsernamePasswordAuthenticationToken.authenticated(jwt.getSubject(), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + jwt.getClaim("role").asString())));
    }
}
