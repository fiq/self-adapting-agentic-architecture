package com.dreamthought.saaa.deterministic;

import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.SealedSetId;
import java.nio.file.Path;
import java.util.List;

public interface SealedCheckRunner {
    SealedSetId setId();
    List<CheckEvidence> check(Path workflow);
}
