package com.dreamthought.saaa.domain;

import java.util.Locale;
import java.util.Objects;

/** A candidate whose committed files repeat the first candidate with that tree in this generation. */
public record DuplicateCandidate(String candidateId, String sameAsCandidateId, MatchKind matchKind) {
    /** Whether the files matched byte for byte, or only after tidying (CHG-037). */
    public enum MatchKind {
        EXACT, TIDIED;

        /** The lower-case word the journal and ledger record. */
        public String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public DuplicateCandidate {
        Objects.requireNonNull(matchKind, "matchKind");
        candidateId = Require.nonBlank(candidateId, "candidateId");
        sameAsCandidateId = Require.nonBlank(sameAsCandidateId, "sameAsCandidateId");
    }
}
