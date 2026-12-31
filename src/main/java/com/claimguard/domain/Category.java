package com.claimguard.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum Category {
    MEAL("meal"),
    CLIENT_ENTERTAINMENT("client_entertainment"),
    HOTEL("hotel"),
    TRANSPORT("transport"),
    OFFICE_SUPPLY("office_supply"),
    IT_EQUIPMENT("it_equipment"),
    PERSONAL("personal"),
    OTHER("other");

    private final String value;

    Category(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    @JsonCreator
    public static Category fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("category must not be null");
        }
        for (Category category : values()) {
            if (category.value.equalsIgnoreCase(value)) {
                return category;
            }
        }
        throw new IllegalArgumentException("unknown category: " + value);
    }
}
