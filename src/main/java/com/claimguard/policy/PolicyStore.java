package com.claimguard.policy;

import com.claimguard.domain.Policy;
import com.claimguard.domain.PolicyRule;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only access to the synthetic company policy catalog.
 */
public final class PolicyStore {

    public static final String DEFAULT_RESOURCE = "policies/policies.yaml";

    private final List<Policy> policies;
    private final Map<String, Policy> byId;

    private PolicyStore(List<Policy> policies) {
        this.policies = List.copyOf(policies);
        Map<String, Policy> index = new LinkedHashMap<>();
        for (Policy policy : policies) {
            if (index.putIfAbsent(policy.id(), policy) != null) {
                throw new IllegalArgumentException("duplicate policy id: " + policy.id());
            }
        }
        this.byId = Collections.unmodifiableMap(index);
    }

    public static PolicyStore loadDefault() {
        return fromResource(DEFAULT_RESOURCE);
    }

    public static PolicyStore fromResource(String resourceName) {
        ClassLoader loader = PolicyStore.class.getClassLoader();
        try (InputStream stream = loader.getResourceAsStream(resourceName)) {
            if (stream == null) {
                throw new IllegalArgumentException("policy resource not found: " + resourceName);
            }
            return fromYaml(stream);
        } catch (IOException e) {
            throw new IllegalStateException("failed to read policy resource: " + resourceName, e);
        }
    }

    public static PolicyStore fromYaml(InputStream stream) {
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            Object root = new Yaml().load(reader);
            return fromRoot(root);
        } catch (IOException e) {
            throw new IllegalStateException("failed to read policy YAML", e);
        }
    }

    private static PolicyStore fromRoot(Object root) {
        Map<String, Object> rootMap = asStringMap(root);
        Object rawPolicies = rootMap.get("policies");
        if (!(rawPolicies instanceof List<?> list)) {
            throw new IllegalArgumentException("policy YAML must contain a top-level 'policies' list");
        }
        List<Policy> parsed = new ArrayList<>();
        for (Object raw : list) {
            parsed.add(parsePolicy(asStringMap(raw)));
        }
        return new PolicyStore(parsed);
    }

    private static Policy parsePolicy(Map<String, Object> raw) {
        String id = requiredText(raw, "id");
        String title = requiredText(raw, "title");
        String category = requiredText(raw, "category");
        String text = requiredText(raw, "text");
        PolicyRule rule = null;
        Object rawRule = raw.get("rule");
        if (rawRule != null) {
            Map<String, Object> ruleMap = asStringMap(rawRule);
            String type = requiredText(ruleMap, "type");
            Map<String, Object> params = asStringMap(ruleMap.get("params"));
            rule = new PolicyRule(type, params);
        }
        return new Policy(id, title, category, text, rule);
    }

    private static String requiredText(Map<String, Object> raw, String key) {
        Object value = raw.get(key);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("policy field must not be blank: " + key);
        }
        return value.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asStringMap(Object value) {
        if (value == null) {
            return Map.of();
        }
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("expected a mapping, got: " + value.getClass());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            result.put(entry.getKey().toString(), entry.getValue());
        }
        return result;
    }

    public List<Policy> policies() {
        return policies;
    }

    public List<Policy> rules() {
        return policies.stream().filter(policy -> policy.rule() != null).toList();
    }

    public Policy get(String policyId) {
        Policy policy = byId.get(policyId);
        if (policy == null) {
            throw new IllegalArgumentException("unknown policy id: " + policyId);
        }
        return policy;
    }

    public int size() {
        return policies.size();
    }
}
