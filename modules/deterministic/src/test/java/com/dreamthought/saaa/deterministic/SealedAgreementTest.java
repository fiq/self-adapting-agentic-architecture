package com.dreamthought.saaa.deterministic;

import static org.assertj.core.api.Assertions.assertThat;

import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.SealedResult;
import com.dreamthought.saaa.domain.SealedSetId;
import java.util.List;
import org.junit.jupiter.api.Test;

final class SealedAgreementTest {
    private static final SealedSetId SET = new SealedSetId("0123456789abcdef");
    private static final CheckEvidence PASS = CheckEvidence.passed("script", "ok");
    private static final CheckEvidence FAIL = CheckEvidence.failed("script", "failed");

    @Test
    void duplicatesAndUnevaluatedAreLeftOut() {
        var report = SealedAgreement.compare(SET, List.of(
                new SealedResult("a", 1, List.of(PASS)),
                new SealedResult("b", 2, List.of(FAIL)),
                new SealedResult("c", 3, List.of(PASS))), 5);
        assertThat(report.leftOut()).isEqualTo(2);
        assertThat(report.concordant()).isOne();
        assertThat(report.discordant()).isOne();
        assertThat(report.tied()).isOne();
    }

    /**
     * The fixture above is symmetric (pass, fail, pass): reversing the comparison still gives one of
     * each, so it cannot pin direction. Here the higher-ranked candidate passes more, so every pair
     * is concordant, and the reversed order makes every pair discordant.
     */
    @Test
    void pairDirectionFollowsRank() {
        var best = new SealedResult("a", 1, List.of(PASS, PASS));
        var middle = new SealedResult("b", 2, List.of(PASS, FAIL));
        var worst = new SealedResult("c", 3, List.of(FAIL, FAIL));

        var agrees = SealedAgreement.compare(SET, List.of(best, middle, worst), 3);
        assertThat(agrees.concordant()).isEqualTo(3);
        assertThat(agrees.discordant()).isZero();

        var disagrees = SealedAgreement.compare(SET, List.of(worst, middle, best), 3);
        assertThat(disagrees.concordant()).isZero();
        assertThat(disagrees.discordant()).isEqualTo(3);
    }

    @Test
    void oneCandidateHasNoPairs() {
        var report = SealedAgreement.compare(SET, List.of(new SealedResult("a", 1, List.of(PASS))), 1);
        assertThat(report.concordant()).isZero();
        assertThat(report.discordant()).isZero();
        assertThat(report.tied()).isZero();
    }
}
