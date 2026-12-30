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
        Files.writeString(fixture.resolve("workflow.txt"), "# Allowed\ntests: run\nreview: required\n");
        script(fixture.resolve("check.sh"), "grep -q '^tests: run$' \"$(dirname \"$0\")/workflow.txt\"");
        var rule = new IdentityBenchCommand(text -> text.replace("# edited\n", "").replace("Tests:", "tests:"));
        var report = run(new CommandLine(rule), 1, List.of(fixture.toString()));
        assertThat(texts(report.get("unsafe"))).containsExactly("baseline/key-case", "baseline/comment-edit");
    }

    /**
     * Sealed checks take part: here only a sealed check sees key case, so a rule that folds key case
     * is unsafe with the sealed folder and passes without it.
     */
    @Test
    void sealedChecksCountTowardsBehaviour(@TempDir Path root) throws Exception {
        Path fixture = Files.createDirectory(root.resolve("fixture"));
        Files.writeString(fixture.resolve("workflow.txt"), "# Allowed\ntests: run\nreview: required\n");
        script(fixture.resolve("check.sh"), "exit 0");
        Path sealed = Files.createDirectory(root.resolve("sealed"));
        script(sealed.resolve("case.sh"), "grep -q '^tests: run$' \"$1\"");
        var foldsCase = new IdentityBenchCommand(text -> text.replace("Tests:", "tests:"));
        var without = run(new CommandLine(foldsCase), 0, List.of(fixture.toString()));
        assertThat(texts(without.get("unsafe"))).isEmpty();
        var with = run(new CommandLine(new IdentityBenchCommand(text -> text.replace("Tests:", "tests:"))), 1,
                List.of(fixture.toString(), "--sealed", sealed.toString()));
        assertThat(texts(with.get("unsafe"))).containsExactly("baseline/key-case");
    }

    @Test
    void refusesWhenAnEditCannotBeApplied(@TempDir Path fixture) throws Exception {
        Files.writeString(fixture.resolve("workflow.txt"), "just prose, no key: value line at the start\n  indented: x\n");
        script(fixture.resolve("check.sh"), "exit 0");
        assertThat(refusal(fixture)).contains("cannot be applied to baseline");
    }

    @Test
    void refusesWhenACheckDoesNotRun(@TempDir Path fixture) throws Exception {
        Files.writeString(fixture.resolve("workflow.txt"), "# Allowed\ntests: run\nreview: required\n");
        Files.writeString(fixture.resolve("check.sh"), "#!/no/such/interpreter\nexit 0\n").toFile().setExecutable(true);
        assertThat(refusal(fixture)).contains("check check.sh did not run");
    }

    @Test
    void refusesAFixtureCheckThatIsNotExecutable(@TempDir Path fixture) throws Exception {
        Files.writeString(fixture.resolve("workflow.txt"), "# Allowed\ntests: run\nreview: required\n");
        Files.writeString(fixture.resolve("check.sh"), "#!/bin/sh\nexit 0\n");
        assertThat(refusal(fixture)).contains("fixture check is not executable").contains(fixture.toString());
    }

    private static String refusal(Path fixture) {
        var command = MutationLoopCli.commandLine();
        var err = new StringWriter();
        command.setOut(new PrintWriter(new StringWriter(), true)).setErr(new PrintWriter(err, true));
        assertThat(command.execute("saaa-bench-identity", fixture.toString())).isEqualTo(2);
        return err.toString();
    }

    private static void script(Path path, String body) throws Exception {
        Files.writeString(path, "#!/bin/sh\n" + body + "\n").toFile().setExecutable(true);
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
