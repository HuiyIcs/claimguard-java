package com.claimguard.support;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class TestData {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    private TestData() {
    }

    public record LabeledClaim(
            Claim claim,
            Action expectedRoute,
            List<String> expectedIssueCodes
    ) {
    }

    public static List<LabeledClaim> labeledClaims() {
        return readLines("data/sample_claims.jsonl", LabeledClaim.class);
    }

    public static List<LabeledClaim> semanticClaims() {
        return readLines("data/semantic_claims.jsonl", LabeledClaim.class);
    }

    public static List<Claim> historyClaims() {
        return readLines("data/history_claims.jsonl", Claim.class);
    }

    public static Claim labeledClaim(String claimId) {
        return labeledClaims().stream()
                .map(LabeledClaim::claim)
                .filter(claim -> claim.claimId().equals(claimId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown test claim: " + claimId));
    }

    private static <T> List<T> readLines(String resourceName, Class<T> type) {
        ClassLoader loader = TestData.class.getClassLoader();
        List<T> result = new ArrayList<>();
        try (InputStream stream = loader.getResourceAsStream(resourceName)) {
            if (stream == null) {
                throw new IllegalArgumentException("test resource not found: " + resourceName);
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.isBlank()) {
                        result.add(MAPPER.readValue(line, type));
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to read test resource: " + resourceName, e);
        }
        return List.copyOf(result);
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }
}
