package com.dreamthought.saaa.domain;

import java.util.List;

public record SealedReport(SealedSetId setId, List<SealedResult> results,
                           long concordant, long discordant, long tied, int leftOut) {
    public SealedReport {
        results = List.copyOf(results);
    }
}
