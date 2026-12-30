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
import picocli.CommandLine;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

final class IdentityBenchAcceptanceTest {
    /** CHG-037 S6: the production rule makes no unsafe merge on the multi-answer fixture. */
    @Test
    void multiAnswerFixtureHasNoUnsafeMerges() {
        var report = onMultiAnswerFixture(MutationLoopCli.commandLine(), 0, "saaa-bench-identity");
        assertThat(report.get("pairs").asInt()).isEqualTo(PAIRS);
        assertThat(texts(report.get("unsafe"))).isEmpty();
        assertThat(texts(report.get("missed_harmless")))
                .containsExactly("blank-line", "colon-spacing", "key-case", "reorder");
    }

    /** CHG-037 S7: a deliberately wrong rule, one that ignores values, is caught. */
    @Test
    void aRuleThatIgnoresValuesIsCaught() {
        var report = onMultiAnswerFixture(new CommandLine(
                new IdentityBenchCommand(text -> text.replaceAll("(?m):.*$", ":"))), 1);
        assertThat(texts(report.get("unsafe"))).contains("baseline/value-change");
    }

    /**
     * Both ways a merge is unsafe are counted: an edit the checks see (key case, here, because the
     * check matches case) and an edit no check sees but that is expected to change meaning (a comment).
     */
    @Test
    void intentAndObservedDifferencesBothPreventMerging(@TempDir Path fixture) throws Exception {
        Files.writeString(fixture.resolve("workflow.txt"), "# Allowed\ntests: run\n");
        Files.writeString(fixture.resolve("check.sh"),
                "#!/bin/sh\ngrep -q '^tests: run$' \"$(dirname \"$0\")/workflow.txt\"\n").toFile().setExecutable(true);
        var rule = new IdentityBenchCommand(text -> text.replace("# edited\n", "").replace("Tests:", "tests:"));
        var report = run(new CommandLine(rule), 1, List.of(fixture.toString()));
        assertThat(texts(report.get("unsafe"))).containsExactly("baseline/key-case", "baseline/comment-edit");
    }

    /** Baseline plus three answers, ten edits each; every edit changes every file here. */
    private static final int PAIRS = 40;

    private static JsonNode onMultiAnswerFixture(CommandLine command, int expectedExit, String... prefix) {
        var fixture = MultiAnswerFixtureAcceptanceTest.fixtureDir();
        var args = new ArrayList<>(List.of(prefix));
        args.addAll(List.of(fixture.toString(), "--sealed",
                fixture.resolveSibling("multi-answer-workflow-sealed").toString()));
        return run(command, expectedExit, args);
    }

    private static JsonNode run(CommandLine command, int expectedExit, List<String> args) {
        var output = new StringWriter();
        command.setOut(new PrintWriter(output, true));
        assertThat(command.execute(args.toArray(String[]::new))).isEqualTo(expectedExit);
        return new ObjectMapper().readTree(output.toString());
    }

    private static List<String> texts(JsonNode array) {
        var out = new ArrayList<String>();
        array.forEach(node -> out.add(node.asString()));
        return out;
    }
}
