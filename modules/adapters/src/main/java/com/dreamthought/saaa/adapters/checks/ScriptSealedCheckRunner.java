package com.dreamthought.saaa.adapters.checks;

import com.dreamthought.saaa.adapters.checks.CommandCheckRunner.CommandCheck;
import com.dreamthought.saaa.deterministic.SealedCheckRunner;
import com.dreamthought.saaa.domain.CheckEvidence;
import com.dreamthought.saaa.domain.CheckStatus;
import com.dreamthought.saaa.domain.SealedSetId;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

public final class ScriptSealedCheckRunner implements SealedCheckRunner {
    private final Path directory;
    private final Duration timeout;
    private final List<Path> scripts;
    private final SealedSetId setId;

    public ScriptSealedCheckRunner(Path folder, Optional<Path> repository) {
        this(folder, repository, Duration.ofMinutes(1));
    }

    ScriptSealedCheckRunner(Path folder, Optional<Path> repository, Duration timeout) {
        this.timeout = timeout;
        if (!Files.isDirectory(folder)) {
            throw new IllegalArgumentException("sealed folder is missing or not a directory: " + folder);
        }
        try {
            directory = folder.toRealPath();
            if (repository.isPresent() && directory.startsWith(repository.get().toRealPath())) {
                throw new IllegalArgumentException("sealed folder must be outside the target repository: " + folder);
            }
            try (var entries = Files.list(directory)) {
                var files = entries.sorted().toList();
                var digest = MessageDigest.getInstance("SHA-256");
                for (Path file : files) {
                    if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        throw new IllegalArgumentException("expected a regular sealed file: " + file);
                    }
                    digest.update(file.getFileName().toString().getBytes(StandardCharsets.UTF_8));
                    digest.update((byte) 0);
                    digest.update(ByteBuffer.allocate(Long.BYTES).putLong(Files.size(file)).array());
                    try (var input = Files.newInputStream(file)) {
                        input.transferTo(new java.security.DigestOutputStream(java.io.OutputStream.nullOutputStream(), digest));
                    }
                }
                setId = new SealedSetId(HexFormat.of().formatHex(digest.digest(), 0, 8));
                scripts = files.stream().filter(file -> {
                    String name = file.getFileName().toString();
                    return name.endsWith(".sh") && !name.startsWith("_");
                }).toList();
            }
            if (scripts.isEmpty()) {
                throw new IllegalArgumentException("sealed folder holds no check (*.sh excluding _ helpers): " + folder);
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("cannot read sealed folder " + folder, exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Override
    public SealedSetId setId() {
        return setId;
    }

    @Override
    public List<CheckEvidence> check(Path workflow) {
        Path absolute = workflow.toAbsolutePath();
        var commands = scripts.stream().map(script -> new CommandCheck(script.getFileName().toString(),
                List.of(script.toString(), absolute.toString()), timeout)).toList();
        var runner = new CommandCheckRunner(commands);
        return commands.stream().map(command -> {
            if (!Files.isRegularFile(absolute)) {
                return CheckEvidence.failed(command.name(), "missing workflow file: " + absolute);
            }
            var evidence = runner.runCheck(directory, command);
            return evidence.status() == CheckStatus.TIMED_OUT
                    ? CheckEvidence.failed(command.name(), evidence.summary()) : evidence;
        }).toList();
    }
}
