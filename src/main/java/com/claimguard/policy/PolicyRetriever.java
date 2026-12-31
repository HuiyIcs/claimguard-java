package com.claimguard.policy;

import com.claimguard.domain.Policy;
import com.claimguard.domain.PolicyHit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic BM25 lexical retrieval over the synthetic policy store.
 *
 * <p>This is the offline baseline. A later stage can add semantic retrieval
 * and fuse rankings while keeping this class independent of model providers.</p>
 */
public final class PolicyRetriever {

    private static final Pattern WORD_PATTERN = Pattern.compile("[a-z0-9_]+");
    private static final Pattern CJK_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]+");
    private static final Set<Character> CJK_STOP = stringToChars(
            "的了和及或与在对为应按须需由中内其该等不可有是个直至从到项"
    );

    private final PolicyStore store;
    private final double k1;
    private final double b;
    private final List<Document> documents;
    private final Map<String, Integer> documentFrequency;
    private final double averageLength;

    public PolicyRetriever(PolicyStore store) {
        this(store, 1.5, 0.75);
    }

    public PolicyRetriever(PolicyStore store, double k1, double b) {
        this.store = store;
        this.k1 = k1;
        this.b = b;
        List<Document> docs = new ArrayList<>();
        for (Policy policy : store.policies()) {
            List<String> tokens = tokenize(policy.title() + " " + policy.text());
            Map<String, Integer> frequencies = new HashMap<>();
            for (String token : tokens) {
                frequencies.merge(token, 1, Integer::sum);
            }
            docs.add(new Document(policy, tokens, frequencies));
        }
        this.documents = List.copyOf(docs);
        Map<String, Integer> df = new HashMap<>();
        for (Document document : documents) {
            for (String token : Set.copyOf(document.tokens())) {
                df.merge(token, 1, Integer::sum);
            }
        }
        this.documentFrequency = Map.copyOf(df);
        this.averageLength = documents.stream().mapToInt(document -> document.tokens().size())
                .average().orElse(1.0);
    }

    public List<PolicyHit> search(String query, int topK, String category) {
        List<String> queryTokens = tokenize(query);
        if (queryTokens.isEmpty()) {
            return List.of();
        }
        Set<String> uniqueQuery = new LinkedHashSet<>(queryTokens);
        int totalDocs = documents.size();
        List<ScoredPolicy> scored = new ArrayList<>();
        for (Document document : documents) {
            if (category != null && !category.equals(document.policy().category())) {
                continue;
            }
            double score = 0.0;
            for (String term : uniqueQuery) {
                int frequency = document.termFrequency().getOrDefault(term, 0);
                if (frequency == 0) {
                    continue;
                }
                int df = documentFrequency.getOrDefault(term, 0);
                double idf = Math.log(1 + (totalDocs - df + 0.5) / (df + 0.5));
                double lengthNorm = k1 * (1 - b + b * document.tokens().size() / Math.max(averageLength, 1.0));
                score += idf * (frequency * (k1 + 1)) / (frequency + lengthNorm);
            }
            if (score > 0) {
                scored.add(new ScoredPolicy(score, document.policy()));
            }
        }
        scored.sort(Comparator
                .comparingDouble(ScoredPolicy::score)
                .reversed()
                .thenComparing(item -> item.policy().id()));
        List<PolicyHit> hits = new ArrayList<>();
        for (int index = 0; index < Math.min(topK, scored.size()); index++) {
            ScoredPolicy item = scored.get(index);
            Policy policy = item.policy();
            hits.add(new PolicyHit(
                    policy.id(),
                    policy.title(),
                    policy.category(),
                    policy.text(),
                    Math.round(item.score() * 1_000_000.0) / 1_000_000.0,
                    "policies.yaml#" + policy.id()
            ));
        }
        return hits;
    }

    public List<PolicyHit> search(String query, int topK) {
        return search(query, topK, (String) null);
    }

    public List<PolicyHit> search(String query, int topK, PolicyCategory category) {
        return search(query, topK, category.value());
    }

    public static List<String> tokenize(String text) {
        String lowered = text.toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        Matcher wordMatcher = WORD_PATTERN.matcher(lowered);
        while (wordMatcher.find()) {
            tokens.add(wordMatcher.group());
        }
        Matcher cjkMatcher = CJK_PATTERN.matcher(lowered);
        while (cjkMatcher.find()) {
            String run = cjkMatcher.group();
            for (int index = 0; index < run.length(); index++) {
                char current = run.charAt(index);
                if (!CJK_STOP.contains(current)) {
                    tokens.add(String.valueOf(current));
                }
            }
            for (int index = 0; index < run.length() - 1; index++) {
                char left = run.charAt(index);
                char right = run.charAt(index + 1);
                if (!(CJK_STOP.contains(left) && CJK_STOP.contains(right))) {
                    tokens.add(run.substring(index, index + 2));
                }
            }
        }
        return tokens;
    }

    private static Set<Character> stringToChars(String value) {
        Set<Character> result = new LinkedHashSet<>();
        for (char character : value.toCharArray()) {
            result.add(character);
        }
        return Set.copyOf(result);
    }

    public enum PolicyCategory {
        GENERAL("general"),
        RECEIPT("receipt"),
        MEAL("meal"),
        CLIENT_ENTERTAINMENT("client_entertainment"),
        HOTEL("hotel"),
        TRANSPORT("transport"),
        APPROVAL("approval"),
        DUPLICATE("duplicate"),
        SAFETY("safety");

        private final String value;

        PolicyCategory(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    private record Document(Policy policy, List<String> tokens, Map<String, Integer> termFrequency) {
    }

    private record ScoredPolicy(double score, Policy policy) {
    }
}
