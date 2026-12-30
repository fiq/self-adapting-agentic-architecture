package com.dreamthought.saaa.deterministic;

import com.dreamthought.saaa.domain.SealedReport;
import com.dreamthought.saaa.domain.SealedResult;
import com.dreamthought.saaa.domain.SealedSetId;
import java.util.List;

public final class SealedAgreement {
    private SealedAgreement() {}

    public static SealedReport compare(SealedSetId setId, List<SealedResult> ranked, int requested) {
        long concordant = 0;
        long discordant = 0;
        long tied = 0;
        int[] passed = ranked.stream().mapToInt(SealedResult::passed).toArray();
        for (int i = 0; i < passed.length; i++) {
            for (int j = i + 1; j < passed.length; j++) {
                if (passed[i] > passed[j]) concordant++;
                else if (passed[i] < passed[j]) discordant++;
                else tied++;
            }
        }
        return new SealedReport(setId, ranked, concordant, discordant, tied, requested - ranked.size());
    }
}
