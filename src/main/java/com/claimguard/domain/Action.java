package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Collection;

/**
 * The four externally meaningful review outcomes.
 */
public enum Action {
    AUTO_APPROVE("auto_approve", 0),
    NEEDS_INFO("needs_info", 1),
    HUMAN_REVIEW("human_review", 2),
    REJECT("reject", 3);

    private final String value;
    private final int priority;

    Action(String value, int priority) {
        this.value = value;
        this.priority = priority;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public int priority() {
        return priority;
    }

    @JsonCreator
    public static Action fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("action must not be null");
        }
        for (Action action : values()) {
            if (action.value.equalsIgnoreCase(value)) {
                return action;
            }
        }
        throw new IllegalArgumentException("unknown action: " + value);
    }

    public static Action mostConservative(Action current, Action other) {
        if (current == null) {
            return other;
        }
        if (other == null) {
            return current;
        }
        return other.priority > current.priority ? other : current;
    }

    public static Action mostConservative(Collection<Action> actions) {
        Action result = AUTO_APPROVE;
        for (Action action : actions) {
            result = mostConservative(result, action);
        }
        return result;
    }
}
