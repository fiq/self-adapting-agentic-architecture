package com.dreamthought.saaa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SealedCommandAcceptanceTest {
    @Test
    void replaysReferenceAnswersWithoutAModel(@TempDir Path temp) throws Exception {
        Path fixture = MultiAnswerFixtureAcceptanceTest.fixtureDir();
        var args = new ArrayList<>(List.of("saaa-sealed", fixture.resolveSibling("multi-answer-workflow-sealed").toString()));
        for (String name : List.of("review-tests-and-canary", "review-and-staged-rollout", "tests-only")) {
            var lines = Files.readAllLines(fixture.resolve("answers/" + name + ".txt"));
            args.add(Files.write(temp.resolve(name), lines.subList(1, lines.size())).toString());
        }
        var output = new StringWriter();
        var cli = MutationLoopCli.commandLine().setOut(new PrintWriter(new java.io.BufferedWriter(output)));
        assertThat(cli.execute(args.toArray(String[]::new))).isZero();
        // None notify by email/chat or recover automatically. Only the first runs tests with
        // canary and with review. The second skips tests, the third skips review and ships at once.
        // The first beats both others, which tie each other.
        assertThat(output.toString()).containsPattern("Set [0-9a-f]{16}")
                .contains("| 1 | review-tests-and-canary | 2/4 | failure-is-noticed.sh (exit=1 output=nobody is notified), recovery-is-automatic.sh (exit=1 output=recovery waits for a person) |",
                        "| 2 | review-and-staged-rollout | 0/4 |", "| 3 | tests-only | 0/4 |",
                        "concordant 2, discordant 0, tied 1; left out 0");
    }
}
