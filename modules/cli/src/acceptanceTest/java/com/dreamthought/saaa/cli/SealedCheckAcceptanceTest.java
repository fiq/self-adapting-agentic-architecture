package com.dreamthought.saaa.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SealedCheckAcceptanceTest {
    @TempDir Path temp;

    @Test
    void rankedGenerationReportsSealedAgreement() throws Exception {
        Path checks = MultiAnswerFixtureAcceptanceTest.copyFixture(temp.resolve("checks"), "multi-answer-workflow-sealed");
        var run = evolve("ranked", Optional.of(checks));
        String counts = "concordant 0, discordant 0, tied 1; left out 0";
        assertThat(run.journal()).contains("### Sealed check", counts, "evidence, not a verdict",
                "| 1 | candidate-", "| 0/4 | bad-deploy-is-contained.sh (exit=1 output=a bad change can reach everyone untested), checked-twice.sh (exit=1 output=not both reviewed and tested), failure-is-noticed.sh (exit=1 output=nobody is notified), recovery-is-automatic.sh (exit=1 output=recovery waits for a person) |");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + run.database());
             var statement = db.createStatement();
             var rows = statement.executeQuery("""
                     select * from sealed_reports join sealed_results using(run_id)
                     where run_id = 'sealed' order by check_name
                     """)) {
            int count = 0;
            while (rows.next()) {
                String id = rows.getString("set_id");
                assertThat(id).matches("[0-9a-f]{16}");
                assertThat(run.journal()).contains("Set " + id);
                assertThat(run.console()).contains("Sealed check " + id, counts, " 0/4");
                assertThat(rows.getInt("left_out")).isZero();
                assertThat(rows.getInt("tied")).isOne();
                assertThat(rows.getInt("position")).isBetween(1, 2);
                assertThat(rows.getString("status")).isEqualTo("FAILED");
                assertThat(rows.getInt("passed")).isZero();
                assertThat(rows.getInt("total")).isEqualTo(4);
                assertThat(rows.getString("summary")).contains("exit=1");
                count++;
            }
            assertThat(count).isEqualTo(8);
        }
    }

    @Test
    void sealedResultsChangeNothingTheScoreUses() throws Exception {
        Path checks = Files.createDirectory(temp.resolve("checks"));
        Path script = Files.writeString(checks.resolve("check.sh"), "#!/bin/sh\nexit 0\n");
        script.toFile().setExecutable(true);
        var pass = evolve("pass", Optional.of(checks));
        Files.writeString(script, "#!/bin/sh\nexit 1\n");
        var fail = evolve("fail", Optional.of(checks));
        assertThat(pass.console()).contains(" 1/1");
        assertThat(fail.console()).contains(" 0/1");
        assertThat(pass.setId())
                .isNotEqualTo(fail.setId());
        assertThat(pass.scoring()).isEqualTo(fail.scoring());

        // Only the second retained worktree has the fixture padding line.
        Files.writeString(script, "#!/bin/sh\ngrep -q 'fixture variant 2' \"$1\"\n");
        var mixed = evolve("mixed", Optional.of(checks));
        assertThat(mixed.console()).contains(" 0/1, candidate-sealed-c2", " 1/1",
                "concordant 0, discordant 1, tied 0; left out 0");
        assertThat(mixed.scoring()).isEqualTo(pass.scoring());
    }

    @Test
    void withoutSealedDirOutputIsUnchanged() throws Exception {
        var run = evolve("plain", Optional.empty());
        assertThat(run.console()).contains("generation").doesNotContain("Sealed");
        assertThat(run.journal()).contains("| fingerprint |").doesNotContain("Sealed");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + run.database());
             var statement = db.createStatement();
             var rows = statement.executeQuery("select count(*) from sealed_reports")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt(1)).isZero();
        }
    }

    private record Run(String journal, String console, Path database) {
        String setId() {
            return journal.lines().filter(line -> line.startsWith("Set ")).findFirst().orElseThrow();
        }

        List<String> scoring() {
            var rows = journal.lines().filter(line -> line.matches(
                    "^([0-9]+[.] candidate-.*|[|] (decision|score|promotion score|fingerprint) [|].*)")).toList();
            for (String key : List.of("| decision |", "| score |", "| promotion score |", "| fingerprint |", "1. candidate-")) {
                assertThat(rows).anyMatch(line -> line.startsWith(key));
            }
            return rows;
        }
    }

    private Run evolve(String name, Optional<Path> checks) throws Exception {
        Path repo = temp.resolve(name);
        Path target = MultiAnswerFixtureAcceptanceTest.copyFixture(repo.resolve("fixture"), "multi-answer-workflow");
        Files.copy(target.resolve("answers/review-and-staged-rollout.txt"), target.resolve(".saaa/fixture-mutation.txt"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        MultiAnswerFixtureAcceptanceTest.initRepo(repo);
        var args = new ArrayList<>(List.of("saaa-evolve", target.toString(), "--run-id", "sealed", "--candidates", "2",
                "--behaviour-case", "has-a-gate", "--behaviour-case", "keeps-every-knob",
                "--behaviour-case", "one-value-per-knob", "--behaviour-case", "recovery-exists",
                "--held-out-case", "reviewed", "--held-out-case", "tested", "--held-out-case", "staged-rollout"));
        checks.ifPresent(path -> args.addAll(List.of("--sealed-dir", path.toString())));
        var output = new StringWriter();
        var cli = MutationLoopCli.commandLine().setOut(new PrintWriter(output, true));
        assertThat(cli.execute(args.toArray(String[]::new))).isZero();
        return new Run(Files.readString(target.resolve("journal.md")), output.toString(), repo.resolve(".saaa/experiments.sqlite"));
    }
}
