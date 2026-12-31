package com.claimguard.policy;

import com.claimguard.domain.PolicyHit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyRetrieverTest {

    private static PolicyStore store;
    private static PolicyRetriever retriever;

    @BeforeAll
    static void setUp() {
        store = PolicyStore.loadDefault();
        retriever = new PolicyRetriever(store);
    }

    @Test
    void loadsAllSyntheticPolicies() {
        assertEquals(12, store.size());
        assertEquals("餐饮费用标准", store.get("POL-MEAL-001").title());
        assertTrue(store.get("POL-RCPT-001").rule() != null);
        assertEquals(12, store.rules().size());
    }

    @Test
    void findsMealPolicy() {
        List<PolicyHit> hits = retriever.search("工作餐 每人每餐 标准", 2, "meal");
        assertFalse(hits.isEmpty());
        assertEquals("POL-MEAL-001", hits.get(0).policyId());
        assertEquals("policies.yaml#POL-MEAL-001", hits.get(0).source());
        assertTrue(hits.get(0).score() > 0);
    }

    @Test
    void findsReceiptPolicy() {
        List<PolicyHit> hits = retriever.search("缺少发票或收据 需要补充材料", 2, "receipt");
        assertFalse(hits.isEmpty());
        assertEquals("POL-RCPT-001", hits.get(0).policyId());
    }

    @Test
    void categoryFilterExcludesOtherPolicies() {
        List<PolicyHit> hits = retriever.search("标准", 10, "hotel");
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().allMatch(hit -> hit.category().equals("hotel")));
    }

    @Test
    void returnsEmptyForUnmatchedQuery() {
        assertTrue(retriever.search("quantum blockchain", 3).isEmpty());
    }

    @Test
    void isDeterministic() {
        List<PolicyHit> first = retriever.search("客户招待 标准 信息不完整", 3);
        List<PolicyHit> second = retriever.search("客户招待 标准 信息不完整", 3);
        assertEquals(
                first.stream().map(PolicyHit::policyId).toList(),
                second.stream().map(PolicyHit::policyId).toList()
        );
    }
}
