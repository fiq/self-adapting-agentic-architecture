package com.dreamthought.saaa.adapters.checks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.CheckStatus;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SealedCheckRunnerIntegrationTest {
    @Test
    void failingTimedOutOrMissingCountsAsFailed(@TempDir Path temp) throws Exception {
        Path dir = Files.createDirectory(temp.resolve("checks"));
        script(dir, "a.sh", "test -f \"$1\"");
        script(dir, "b.sh", "exit 9");
        script(dir, "c.sh", "exec sleep 10");
        script(dir, "_helper.sh", "exit 1");
        var runner = new ScriptSealedCheckRunner(dir, Optional.empty(), Duration.ofMillis(500));
        var evidence = runner.check(Files.createFile(temp.resolve("workflow file")));
        assertThat(evidence).extracting(CheckEvidence::status)
                .containsExactly(CheckStatus.PASSED, CheckStatus.FAILED, CheckStatus.FAILED);
        assertThat(evidence.get(1).summary()).contains("exit=9");
        assertThat(evidence.get(2).summary()).contains("timed out");
        assertThat(runner.check(temp.resolve("missing"))).hasSize(3).allSatisfy(check -> {
            assertThat(check.status()).isEqualTo(CheckStatus.FAILED);
            assertThat(check.summary()).contains("missing workflow");
        });
    }

    @Test
    void refusesToRunChecksEditedAfterTheSetWasHashed(@TempDir Path temp) throws Exception {
        Path dir = Files.createDirectory(temp.resolve("checks"));
        script(dir, "a.sh", "exit 1");
        var runner = new ScriptSealedCheckRunner(dir, Optional.empty(), Duration.ofSeconds(5));
        Path workflow = Files.createFile(temp.resolve("workflow"));
        script(dir, "a.sh", "exit 0");
        assertThatThrownBy(() -> runner.check(workflow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("changed after the run started");
    }

    @Test
    void aSymlinkedWorkflowFileFails(@TempDir Path temp) throws Exception {
        Path dir = Files.createDirectory(temp.resolve("checks"));
        script(dir, "a.sh", "exit 0");
        var runner = new ScriptSealedCheckRunner(dir, Optional.empty(), Duration.ofSeconds(5));
        Path real = Files.createFile(temp.resolve("elsewhere"));
        Path link = Files.createSymbolicLink(temp.resolve("workflow"), real);
        assertThat(runner.check(link)).singleElement().satisfies(check -> {
            assertThat(check.status()).isEqualTo(CheckStatus.FAILED);
            assertThat(check.summary()).contains("symlink");
        });
    }

    @Test
    void refusesACheckThatIsNotExecutable(@TempDir Path temp) throws Exception {
        Path dir = Files.createDirectory(temp.resolve("checks"));
        Files.writeString(dir.resolve("a.sh"), "#!/bin/sh\nexit 0\n");
        assertThatThrownBy(() -> new ScriptSealedCheckRunner(dir, Optional.empty(), Duration.ofSeconds(5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not executable");
    }

    private static void script(Path dir, String name, String body) throws Exception {
        Files.writeString(dir.resolve(name), "#!/bin/sh\n" + body + "\n").toFile().setExecutable(true);
    }
}
