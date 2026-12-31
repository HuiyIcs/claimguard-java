package com.claimguard.service;

import com.claimguard.domain.Action;
import com.claimguard.domain.Claim;
import com.claimguard.domain.ClaimStatus;
import com.claimguard.domain.ReceiptUse;
import com.claimguard.support.TestData;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=${CG_RECEIPT_TEST_URL:jdbc:h2:mem:receipt_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1}",
        "spring.datasource.driver-class-name=${CG_RECEIPT_TEST_DRIVER:org.h2.Driver}",
        "spring.datasource.username=${CG_RECEIPT_TEST_USER:sa}",
        "spring.datasource.password=${CG_RECEIPT_TEST_PASSWORD:}"
})
@ActiveProfiles("test")
@Transactional
@Import(ReceiptLookupTest.CaptureConfig.class)
class ReceiptLookupTest {
    @Autowired ClaimService claims;
    @Autowired ClaimWorkflowService workflow;
    @Autowired JdbcTemplate db;
    @Autowired SelectLog selects;

    @TestConfiguration
    static class CaptureConfig {
        @Bean SelectLog selects() { return new SelectLog(); }
    }

    // Count actual MyBatis queries, not calls to a mocked service or mapper.
    @Intercepts(@Signature(type = StatementHandler.class, method = "query",
            args = {Statement.class, ResultHandler.class}))
    static class SelectLog implements Interceptor {
        final List<String> sql = new ArrayList<>();

        @Override
        public Object intercept(Invocation call) throws Throwable {
            var statement = (StatementHandler) call.getTarget();
            sql.add(statement.getBoundSql().getSql().replaceAll("\\s+", " ").strip());
            return call.proceed();
        }
    }

    private void seedHistory(int size) {
        var ids = IntStream.range(0, size).mapToObj(i -> "LOOKUP-" + i).toList();
        db.batchUpdate("""
                INSERT INTO cg_claim (claim_id,idempotency_key,request_hash,employee_id,department,
                    submitted_date,notes,status,version,thread_id,created_at,updated_at)
                VALUES (?,?,'test','OTHER','Sales',CURRENT_DATE,'','approved',1,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, ids, 250, (ps, id) -> {
            ps.setString(1, id);
            ps.setString(2, id);
            ps.setString(3, id);
        });
        db.batchUpdate("""
                INSERT INTO cg_claim_item (claim_id,item_id,category,amount,currency,expense_date,vendor,description,receipt_id)
                VALUES (?,'1','office_supply',10,'CNY',CURRENT_DATE,'vendor','paper',?)
                """, ids, 250, (ps, id) -> {
            ps.setString(1, id);
            ps.setString(2, id.equals("LOOKUP-0") ? "RCP-9001" : id);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 1000})
    void lookupQueryCountStaysConstantAcrossHistorySizes(int size) {
        seedHistory(size);
        Claim claim = TestData.labeledClaim("CLM-0013");
        claims.submit(claim, "subject");
        selects.sql.clear();
        var result = claims.matchingReceiptUses(claim);
        System.out.printf("RECEIPT_LOOKUP history=%d queries=%d rows=%d%n", size, selects.sql.size(), result.size());
        assertEquals(1, selects.sql.size());
        assertEquals(List.of(new ReceiptUse("RCP-9001", "LOOKUP-0")), result);
        if (size == 1000 && Boolean.TRUE.equals(db.execute(
                (org.springframework.jdbc.core.ConnectionCallback<Boolean>) connection ->
                        "MySQL".equals(connection.getMetaData().getDatabaseProductName())))) {
            var plan = db.queryForList("EXPLAIN " + selects.sql.get(0), "RCP-9001", claim.claimId());
            System.out.println("RECEIPT_PLAN " + plan);
        }
    }

    @Test
    void noNumberSkipsLookupButStillChecksMissingReceipt() {
        var claim = TestData.labeledClaim("CLM-0004");
        claims.submit(claim, "missing");
        selects.sql.clear();
        assertTrue(claims.matchingReceiptUses(claim).isEmpty());
        assertTrue(selects.sql.isEmpty());
        assertEquals(Action.NEEDS_INFO, workflow.reviewAndRecord(claim.claimId()).decision().action());
    }

    @Test
    void multipleNumbersUseOneQueryAndReturnOnlyTheMatchingClaims() {
        seedHistory(3);
        db.update("UPDATE cg_claim_item SET receipt_id='RCP-1019A' WHERE claim_id='LOOKUP-0'");
        db.update("UPDATE cg_claim_item SET receipt_id='RCP-1019C' WHERE claim_id='LOOKUP-1'");
        var claim = TestData.labeledClaim("CLM-0019");
        claims.submit(claim, "several");
        selects.sql.clear();
        var matches = claims.matchingReceiptUses(claim);
        assertEquals(1, selects.sql.size());
        assertEquals(2, matches.size());
        assertEquals(Set.of(new ReceiptUse("RCP-1019A", "LOOKUP-0"),
                new ReceiptUse("RCP-1019C", "LOOKUP-1")), Set.copyOf(matches));
        var result = workflow.reviewAndRecord(claim.claimId()).decision();
        assertEquals(Action.HUMAN_REVIEW, result.action());
        assertEquals(List.of("RCP-1019A", "RCP-1019C"), result.findings().stream()
                .map(f -> f.details().get("receipt_id")).toList());
    }

    @ParameterizedTest
    @EnumSource(ClaimStatus.class)
    void rejectedHistoryReleasesTheNumberWhileOpenAndApprovedClaimsStillCount(ClaimStatus status) {
        seedHistory(1);
        db.update("UPDATE cg_claim SET status=? WHERE claim_id='LOOKUP-0'", status.value());
        var claim = TestData.labeledClaim("CLM-0013");
        claims.submit(claim, "status");
        var result = workflow.reviewAndRecord(claim.claimId()).decision();
        if (status == ClaimStatus.REJECTED || status == ClaimStatus.WITHDRAWN) {
            assertTrue(result.findings().isEmpty());
            assertEquals(Action.AUTO_APPROVE, result.action());
        } else {
            assertEquals(Action.HUMAN_REVIEW, result.action());
            assertEquals("duplicate_receipt", result.findings().get(0).code());
            assertEquals(List.of(claim.claimId(), "LOOKUP-0"),
                    result.findings().get(0).details().get("matched_claim_ids"));
        }
        assertTrue(claims.verifyAudit(claim.claimId()).ok());
    }

    @Test
    void duplicateWithinCurrentClaimSurvivesLookupDeduplication() {
        var claim = TestData.labeledClaim("CLM-0029");
        claims.submit(claim, "within");
        selects.sql.clear();
        assertTrue(claims.matchingReceiptUses(claim).isEmpty());
        assertEquals(1, selects.sql.size());
        assertEquals(2, selects.sql.get(0).chars().filter(ch -> ch == '?').count());
        var result = workflow.reviewAndRecord(claim.claimId()).decision();
        assertEquals(Action.HUMAN_REVIEW, result.action());
        var finding = result.findings().get(0);
        assertEquals("duplicate_receipt", finding.code());
        assertEquals(2, finding.details().get("occurrences_in_current_claim"));
        assertEquals(List.of(claim.claimId()), finding.details().get("matched_claim_ids"));
    }
}
