package com.claimguard.eval;

import com.claimguard.agent.AgentResponseParser;
import com.claimguard.domain.Claim;
import com.claimguard.rules.RuleEngine;
import com.claimguard.support.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "claimguard.agent.enabled=${CG_LIVE:false}"})
@EnabledIfEnvironmentVariable(named="CLAIMGUARD_DB_URL", matches="jdbc:mysql://(localhost|127\\.0\\.0\\.1):[0-9]+/claimguard_eval(_[a-zA-Z0-9]+)?[?]?.*")
class ReviewEvaluationIT {
    @Autowired org.springframework.core.env.Environment environment;
    @Autowired com.claimguard.security.Tokens auth;
    @Autowired com.claimguard.security.Directory directory;

    private String token(String id,String role,String department) {
        if (directory.find(id)==null)
            db.update("INSERT INTO cg_account (staff_id,login_name,full_name,role_code,department,pass_hash) VALUES (?,?,?,?,?,?)",
                    id,"test-"+id,id,role,department,"disabled");
        return auth.issue(directory.find(id));
    }
    @Autowired JdbcTemplate db;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired RuleEngine rules;
    @Autowired ObservationRegistry observations;
    @MockitoSpyBean com.claimguard.agent.ClaimReviewTools reviewTools;
    @MockitoSpyBean AgentResponseParser parser;
    @Value("${claimguard.agent.enabled}") boolean live;
    private volatile String parse;
    private final List<List<Integer>> tokens = Collections.synchronizedList(new ArrayList<>());

    @Test
    void compare() throws Exception {
        http.getRestTemplate().getInterceptors().add((req, body, chain) -> {
            if (!req.getHeaders().containsKey(HttpHeaders.AUTHORIZATION)) {
                req.getHeaders().setBearerAuth(token("FIN-001", "FINANCE","财务部"));
            }
            return chain.execute(req, body);
        });
        String database = db.queryForObject("select database()", String.class);
        assertTrue(database.matches("claimguard_eval(_[a-zA-Z0-9]+)?"));
        assertEquals(0, db.queryForObject("select count(*) from cg_claim", Integer.class));
        if (live && !environment.matchesProfiles("local")) assertFalse(Set.of("", "offline-test", "test-key").contains(
                System.getenv().getOrDefault("AI_DASHSCOPE_API_KEY", "")));
        doAnswer(call -> {
            parse = "failed";
            Object result = call.callRealMethod();
            parse = "ok";
            return result;
        }).when(parser).parse(any(), any());
        observations.observationConfig().observationHandler(new ObservationHandler<ChatModelObservationContext>() {
            public boolean supportsContext(Observation.Context c) { return c instanceof ChatModelObservationContext; }
            public void onStop(ChatModelObservationContext c) {
                var response = c.getResponse();
                var usage = response == null ? null : response.getMetadata().getUsage();
                if (usage == null || usage.getTotalTokens() == null || usage.getTotalTokens() <= 0)
                    tokens.add(null);
                else tokens.add(Arrays.asList(usage.getPromptTokens(), usage.getCompletionTokens()));
            }
        });
        Path path = Path.of("target/evaluation", database + (live ? "-live" : "-rules") + ".jsonl");
        Files.createDirectories(path.getParent());
        var history = TestData.historyClaims();
        for (Claim c : history) submit(c);
        Map<String,Stats> stats = new TreeMap<>();
        int parsed = 0;
        try (var writer = Files.newBufferedWriter(path)) {
            for (var sample : Stream.concat(TestData.labeledClaims().stream(), TestData.semanticClaims().stream()).toList()) {
                Claim c = sample.claim();
                var baseline = rules.evaluate(c, history);
                submit(c);
                String url = "/api/claims/" + c.claimId();
                tokens.clear();
                clearInvocations(reviewTools);
                parse = "not_reached";
                long start = System.nanoTime();
                var response = http.postForEntity(url + "/review", null, JsonNode.class);
                long ms = (System.nanoTime() - start) / 1_000_000;
                assertEquals(200, response.getStatusCode().value(), c.claimId());
                JsonNode decision = response.getBody().required("decision");
                assertTrue(http.getForObject(url + "/audit/verify", JsonNode.class).required("ok").asBoolean(), c.claimId());
                Map<String,Object> row = new LinkedHashMap<>();
                row.put("id", c.claimId());
                row.put("expected", sample.expectedRoute());
                row.put("expected_codes", sample.expectedIssueCodes());
                row.put("rule_route", baseline.routeHint());
                row.put("rule_codes", baseline.issueCodes());
                row.put("decision", decision);
                row.put("review_ms", ms);
                row.put("parser", parse);
                row.put("tools", mockingDetails(reviewTools).getInvocations().stream()
                        .map(i -> i.getMethod().getName()).toList());
                row.put("observed_token_pairs", new ArrayList<>(tokens));
                stats.computeIfAbsent(c.claimId().substring(0, 3), k -> new Stats())
                        .add(sample, decision, parse, baseline.routeHint().value());
                writer.write(json.writeValueAsString(row));
                writer.newLine();
                writer.flush();
                if ("ok".equals(parse)) parsed++;
                if (!live) {
                    assertEquals(baseline.routeHint().value(), decision.required("action").asText());
                    Set<String> codes = new HashSet<>();
                    decision.required("findings").forEach(f -> codes.add(f.required("code").asText()));
                    assertEquals(baseline.issueCodes(), codes);
                }
                if (live && c.claimId().equals("CLM-0001"))
                    assertEquals("ok", parse, "First live review failed. Check provider before continuing.");
            }
        }
        if (live) assertTrue(parsed > 0);
        else {
            String url = "/api/claims/CLM-0006";
            var approval = Map.of("expected_version", 1, "decision", "approve",
                    "reviewer", "eval-reviewer", "comment", "synthetic verification");
            assertEquals("approved", http.postForObject(url + "/decision", approval,
                    JsonNode.class).required("status").asText());
            assertEquals(409, http.postForEntity(url + "/decision", approval, String.class).getStatusCode().value());
            assertTrue(http.getForObject(url + "/audit/verify", JsonNode.class).required("ok").asBoolean());
        }
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of(path + ".summary.json").toFile(),
                Map.of("live_requested", live, "datasets", stats));
    }

    static class Stats {
        public int total, ruleCorrect, finalCorrect, issueSetCorrect, addedCorrect, lostCorrect;
        public int parserAttempts, parserFailures, skippedHardReject, missingParser, modelRiskHits, falseAlerts;

        void add(TestData.LabeledClaim sample, JsonNode decision, String parse, String baseline) {
            total++;
            boolean before = baseline.equals(sample.expectedRoute().value());
            boolean after = decision.required("action").asText().equals(sample.expectedRoute().value());
            if (before) ruleCorrect++;
            if (after) finalCorrect++;
            if (!before && after) addedCorrect++;
            if (before && !after) lostCorrect++;
            if (baseline.equals("reject")) skippedHardReject++;
            else if (parse.equals("not_reached")) missingParser++;
            else {
                parserAttempts++;
                if (parse.equals("failed")) parserFailures++;
            }
            Set<String> actual = new HashSet<>();
            Set<String> semantic = new HashSet<>();
            for (JsonNode f : decision.required("findings")) {
                String code = f.required("code").asText();
                actual.add(code);
                if ("model".equals(f.path("details").path("source").asText())) semantic.add(code);
            }
            var expected = Set.copyOf(sample.expectedIssueCodes());
            if (actual.equals(expected)) issueSetCorrect++;
            if (sample.claim().claimId().startsWith("SEM-")) {
                if (!expected.isEmpty() && semantic.equals(expected)) modelRiskHits++;
                if (expected.isEmpty() && !semantic.isEmpty()) falseAlerts++;
            }
        }
    }

    private void submit(Claim c) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token(c.employeeId(), "EMPLOYEE",c.department()));
        headers.set("Idempotency-Key", "eval-" + c.claimId());
        assertEquals(201, http.postForEntity("/api/claims", new HttpEntity<>(c, headers),
                JsonNode.class).getStatusCode().value(), c.claimId());
    }
}
