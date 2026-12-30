package com.dreamthought.saaa.cli;

import com.dreamthought.saaa.adapters.checks.CommandCheckRunner;
import com.dreamthought.saaa.adapters.checks.ScriptSealedCheckRunner;
import com.dreamthought.saaa.deterministic.TidyText;
import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.CheckStatus;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import picocli.CommandLine;
import tools.jackson.databind.ObjectMapper;

/**
 * Measures the candidate identity rule against a target's own checks (CHG-037).
 *
 * <p>Each edit in {@link #EDITS} is applied to the fixture's workflow and answer files. The pair
 * (original, edited) is merged when the identity rule maps both to the same text. A merge is unsafe
 * when the two files behave differently under the checks, or when the edit is expected to change
 * meaning even if no check reads it (a comment: the proposer reads it next round).
 *
 * <p>The edits find their own target line (the first {@code key: value} line), so they apply to any
 * fixture whose workflow is line-oriented. The run refuses (exit 2) rather than report a number it did
 * not measure: when an edit cannot be applied to a file, when a check does not run (fails to start,
 * times out), or when a fixture check is not executable. Scripts run through
 * {@link ScriptSealedCheckRunner}, with its timeout and scrubbed environment; files starting with
 * {@code _} are helpers, not checks.
 *
 * <p>Edits marked SAME are presumed harmless for a line-oriented config whose reader ignores case,
 * spacing and order, as the multi-answer fixture's does. A rule that merges one is flagged only when a
 * check sees the difference, so on a target whose reader is case- or order-sensitive, its checks have
 * to say so. Files are read and written as ISO-8859-1, which maps bytes one to one, and compared with
 * the same byte-level {@link TidyText#tidiedText} the Git identity uses.
 */
@CommandLine.Command(name = "saaa-bench-identity", mixinStandardHelpOptions = true,
        description = "Measure the candidate identity rule against a fixture's checks. "
                + "Prints JSON; exits 1 if any merge is unsafe, 2 if something could not be measured.")
public final class IdentityBenchCommand implements Callable<Integer> {
    @CommandLine.Parameters(index = "0", paramLabel = "<fixture>",
            description = "Folder with workflow.txt, its check scripts (*.sh, not _*) and optional answers/.")
    Path fixture;

    @CommandLine.Option(names = "--sealed", paramLabel = "<dir>",
            description = "Sealed checks, each given the workflow file as $1.")
    Path sealed;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    private final UnaryOperator<String> identity;

    public IdentityBenchCommand() {
        this(IdentityBenchCommand::productionIdentity);
    }

    /** The tidied bytes the Git identity hashes, or the file itself when it is binary. */
    private static String productionIdentity(String text) {
        return TidyText.tidiedText(text.getBytes(BYTES)).map(bytes -> new String(bytes, BYTES)).orElse(text);
    }

    /** Maps every byte to one character and back, so no file is altered by reading it. */
    private static final Charset BYTES = StandardCharsets.ISO_8859_1;

    /** Exit code when the benchmark could not measure what it reports. */
    private static final int NOT_MEASURED = 2;

    /** For tests: measure a different identity rule, such as a deliberately wrong one. */
    IdentityBenchCommand(UnaryOperator<String> identity) {
        this.identity = identity;
    }

    /** Whether an edit should leave the file the same answer. */
    private enum Expected { SAME, DIFFERENT }

    private record Edit(String name, Expected expected, UnaryOperator<String> apply) {}

    /** The first non-comment {@code key: value} line; group 1 is the key, group 2 the value. */
    private static final Pattern FIELD = Pattern.compile("(?m)^([A-Za-z][\\w-]*):[ \\t]*(.*)$");

    private static final List<Edit> EDITS = List.of(
            new Edit("eof-newline", Expected.SAME, text -> text + "\n"),
            new Edit("crlf", Expected.SAME, text -> text.replace("\n", "\r\n")),
            new Edit("trailing-space", Expected.SAME, text -> onField(text, field -> field.group() + "   ")),
            new Edit("blank-line", Expected.SAME, text -> onField(text, field -> "\n" + field.group())),
            new Edit("colon-spacing", Expected.SAME,
                    text -> onField(text, field -> field.group(1) + " : " + field.group(2))),
            new Edit("key-case", Expected.SAME, text -> onField(text, field -> capitalise(field.group(1))
                    + field.group().substring(field.group(1).length()))),
            new Edit("reorder", Expected.SAME, IdentityBenchCommand::reverseFields),
            new Edit("comment-edit", Expected.DIFFERENT, text -> "# edited\n" + text),
            new Edit("dup-key", Expected.DIFFERENT, text -> onField(text, field -> field.group() + "\n" + field.group())),
            new Edit("value-change", Expected.DIFFERENT,
                    text -> onField(text, field -> field.group(1) + ": " + field.group(2) + "-changed")));

    private static String onField(String text, Function<Matcher, String> replace) {
        Matcher field = FIELD.matcher(text);
        if (!field.find()) return text;
        return text.substring(0, field.start()) + replace.apply(field) + text.substring(field.end());
    }

    private static String capitalise(String word) {
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    /** Reverses the order of the {@code key: value} lines in place; every other line stays put. */
    private static String reverseFields(String text) {
        var lines = new ArrayList<>(List.of(text.split("\n", -1)));
        var positions = new ArrayList<Integer>();
        for (int i = 0; i < lines.size(); i++) {
            if (FIELD.matcher(lines.get(i)).matches()) positions.add(i);
        }
        var fields = new ArrayList<String>();
        positions.forEach(i -> fields.add(lines.get(i)));
        Collections.reverse(fields);
        for (int k = 0; k < positions.size(); k++) lines.set(positions.get(k), fields.get(k));
        return String.join("\n", lines);
    }

    @Override
    public Integer call() throws IOException {
        try {
            return measure();
        } catch (NotMeasured refusal) {
            spec.commandLine().getErr().println("not measured: " + refusal.getMessage());
            return NOT_MEASURED;
        }
    }

    /** Something the report would otherwise silently count as a measurement. */
    private static final class NotMeasured extends RuntimeException {
        NotMeasured(String message) {
            super(message);
        }
    }

    private int measure() throws IOException {
        requireRunnableFixtureChecks();
        var bases = new LinkedHashMap<String, String>();
        bases.put("baseline", Files.readString(fixture.resolve("workflow.txt"), BYTES));
        Path answers = fixture.resolve("answers");
        if (Files.isDirectory(answers)) {
            try (var files = Files.list(answers)) {
                for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                    bases.put("answer:" + file.getFileName(), Files.readString(file, BYTES));
                }
            }
        }
        var sealedChecks = Optional.ofNullable(sealed).map(dir -> new ScriptSealedCheckRunner(dir, Optional.empty()));

        var unsafe = new ArrayList<String>();
        var missedHarmless = new TreeSet<String>();
        int pairs = 0;
        int harmless = 0;
        int mergedHarmless = 0;
        for (var base : bases.entrySet()) {
            String original = base.getValue();
            var before = behaviour(original, sealedChecks);
            for (Edit edit : EDITS) {
                String edited = edit.apply().apply(original);
                if (edited.equals(original)) {
                    throw new NotMeasured("edit " + edit.name() + " cannot be applied to " + base.getKey()
                            + " (it needs a non-comment key: value line)");
                }
                pairs++;
                boolean merged = identity.apply(original).equals(identity.apply(edited));
                boolean behavesTheSame = before.equals(behaviour(edited, sealedChecks));
                if (merged && (!behavesTheSame || edit.expected() == Expected.DIFFERENT)) {
                    unsafe.add(base.getKey() + "/" + edit.name());
                }
                if (edit.expected() == Expected.SAME) {
                    harmless++;
                    if (merged) mergedHarmless++;
                    else missedHarmless.add(edit.name());
                }
            }
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("pairs", pairs);
        report.put("unsafe", unsafe);
        report.put("harmless_merged_share", harmless == 0 ? null : Math.round(100.0 * mergedHarmless / harmless) / 100.0);
        report.put("missed_harmless", missedHarmless);
        spec.commandLine().getOut().println(new ObjectMapper().writeValueAsString(report));
        return unsafe.isEmpty() ? 0 : 1;
    }

    private void requireRunnableFixtureChecks() throws IOException {
        try (var files = Files.list(fixture)) {
            var checks = files.filter(IdentityBenchCommand::isCheck).toList();
            if (checks.isEmpty()) throw new NotMeasured("no check (*.sh, not _*) in fixture " + fixture);
            for (Path check : checks) {
                if (!Files.isExecutable(check)) {
                    throw new NotMeasured("fixture check is not executable (chmod +x, start it with #!): " + check);
                }
            }
        }
    }

    private static boolean isCheck(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".sh") && !name.startsWith("_");
    }

    /** Pass or fail of every fixture check, then every sealed check, for one version of the file. */
    private List<Boolean> behaviour(String text, Optional<ScriptSealedCheckRunner> sealedChecks) throws IOException {
        Path copy = Files.createTempDirectory("saaa-identity-");
        try {
            // Fixture checks read workflow.txt beside themselves, so each version gets its own copy.
            try (var scripts = Files.list(fixture)) {
                for (Path script : scripts.filter(path -> path.toString().endsWith(".sh")).toList()) {
                    Files.copy(script, copy.resolve(script.getFileName()));
                }
            }
            Path workflow = Files.writeString(copy.resolve("workflow.txt"), text, BYTES);
            var evidence = new ArrayList<>(new ScriptSealedCheckRunner(copy, Optional.empty()).check(workflow));
            sealedChecks.ifPresent(checks -> evidence.addAll(checks.check(workflow)));
            for (CheckEvidence check : evidence) {
                if (!CommandCheckRunner.ran(check)) {
                    throw new NotMeasured("check " + check.name() + " did not run: " + check.summary());
                }
            }
            return evidence.stream().map(CheckEvidence::status).map(CheckStatus.PASSED::equals).toList();
        } finally {
            try (var paths = Files.walk(copy)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
