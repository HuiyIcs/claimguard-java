package com.claimguard.eval;

import com.claimguard.domain.Action;
import com.claimguard.support.TestData;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SemanticDatasetTest {
    @Test
    void pairsHaveDistinctReceiptsAndBalancedLabels() {
        var samples = TestData.semanticClaims();
        var ids = new HashSet<String>();
        var receipts = new HashSet<String>();
        var counts = new HashMap<String,Integer>();
        for (var s : samples) {
            var claim = s.claim();
            assertTrue(ids.add(claim.claimId()));
            var item = claim.items().get(0);
            assertTrue(receipts.add(item.receiptId()));
            boolean clean = s.expectedIssueCodes().isEmpty();
            assertEquals(clean ? Action.AUTO_APPROVE : Action.HUMAN_REVIEW, s.expectedRoute());
            if (!clean) {
                assertEquals(1, s.expectedIssueCodes().size());
                counts.merge(s.expectedIssueCodes().get(0), 1, Integer::sum);
                assertEquals(1, samples.stream().filter(t -> t.expectedIssueCodes().isEmpty())
                        .map(t -> t.claim().items().get(0))
                        .filter(i -> i.businessPurpose().equals(item.businessPurpose())
                                && i.category() == item.category() && i.amount().equals(item.amount())
                                && !i.description().equals(item.description())).count());
            }
        }
        assertEquals(24, samples.size());
        assertEquals(Map.of("personal_use_suspected",4,"purpose_conflict",4,"category_mismatch",4), counts);
    }
}
