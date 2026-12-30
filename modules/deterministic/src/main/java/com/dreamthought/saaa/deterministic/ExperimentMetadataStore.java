package com.dreamthought.saaa.deterministic;

import com.dreamthought.saaa.domain.AgentUsage;
import com.dreamthought.saaa.domain.Candidate;
import com.dreamthought.saaa.domain.FitnessResult;
import com.dreamthought.saaa.domain.GenerationRecord;
import com.dreamthought.saaa.domain.SealedReport;

public interface ExperimentMetadataStore {
    void recordCandidate(Candidate candidate);

    void recordFitness(FitnessResult result);

    /**
     * Records the usage observed while proposing one candidate.
     *
     * <p>Abstract rather than a default no-op on purpose. An absent usage observation is audit
     * evidence and has to become a row of unavailable fields; silently dropping it would make an
     * unavailable observation indistinguishable from a lost write.
     */
    void recordUsage(Candidate candidate, AgentUsage usage);

    /**
     * Records one generation's ranking, winner, shared fingerprint, evidence count and spread.
     *
     * <p>Abstract rather than a default no-op on purpose. A store that silently does nothing here
     * would let a generation run, report a winner and leave no trace of how it was selected, and the
     * test that checked the record would pass against a store that never wrote one.
     */
    void recordGeneration(GenerationRecord record);

    /**
     * Records the sealed post-ranking report for a run (CHG-036).
     *
     * <p>Abstract for the same reason as {@link #recordGeneration}: a sealed report the journal shows
     * but the ledger silently dropped would read as recorded when it was not. Called only after the
     * generation is ranked and recorded, so nothing the score uses can depend on it.
     */
    void recordSealed(String runId, SealedReport report);
}
