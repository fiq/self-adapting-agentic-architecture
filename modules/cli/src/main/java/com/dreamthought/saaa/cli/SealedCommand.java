package com.dreamthought.saaa.cli;

import com.dreamthought.saaa.adapters.checks.ScriptSealedCheckRunner;
import com.dreamthought.saaa.adapters.journal.SealedOutput;
import com.dreamthought.saaa.deterministic.SealedAgreement;
import com.dreamthought.saaa.domain.SealedResult;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine;

@CommandLine.Command(name = "saaa-sealed", mixinStandardHelpOptions = true,
        description = "Replay sealed checks on workflow files in rank order.")
public final class SealedCommand implements Callable<Integer> {
    @CommandLine.Parameters(index = "0", paramLabel = "<sealed-dir>")
    private Path directory;

    @CommandLine.Parameters(index = "1..*", arity = "1..*", paramLabel = "<workflow-file>")
    private List<Path> files;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    @Override
    public Integer call() {
        var runner = new ScriptSealedCheckRunner(directory, Optional.empty());
        var results = new ArrayList<SealedResult>();
        for (Path file : files) {
            results.add(new SealedResult(file.getFileName().toString(), results.size() + 1, runner.check(file)));
        }
        var report = SealedAgreement.compare(runner.setId(), results, files.size());
        var out = spec.commandLine().getOut();
        out.print(SealedOutput.render(report));
        out.flush();
        return 0;
    }
}
