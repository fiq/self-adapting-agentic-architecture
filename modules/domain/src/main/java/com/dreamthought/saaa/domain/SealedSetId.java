package com.dreamthought.saaa.domain;

public record SealedSetId(String value) {
    public SealedSetId {
        if (!value.matches("[0-9a-f]{16}")) {
            throw new IllegalArgumentException("expected the first 16 hex digits of SHA-256");
        }
    }
}
