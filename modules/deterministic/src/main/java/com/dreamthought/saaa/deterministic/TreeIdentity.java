package com.dreamthought.saaa.deterministic;

import java.util.Objects;

/**
 * A candidate's identity two ways: {@code tidied} decides whether it repeats another candidate,
 * {@code exact} (every byte) records whether that repeat needed tidying (CHG-037).
 */
public record TreeIdentity(String tidied, String exact) {
    public TreeIdentity {
        Objects.requireNonNull(tidied, "tidied");
        Objects.requireNonNull(exact, "exact");
    }
}
