package com.dreamthought.saaa.domain;

import java.util.List;

public record SealedResult(String candidateId, int rank, List<CheckEvidence> checks) {
    public SealedResult {
        candidateId = Require.nonBlank(candidateId, "candidateId");
        checks = List.copyOf(checks);
    }

    public int passed() {
        return (int) checks.stream().filter(check -> check.status() == CheckStatus.PASSED).count();
    }

    public int total() {
        return checks.size();
    }
}
