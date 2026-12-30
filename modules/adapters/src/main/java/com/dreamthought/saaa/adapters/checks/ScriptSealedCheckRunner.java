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
            List<Path> files;
            try (var entries = Files.list(directory)) {
                files = entries.sorted().toList();
            }
            setId = hash(files);
            scripts = files.stream().filter(file -> {
                String name = file.getFileName().toString();
                return name.endsWith(".sh") && !name.startsWith("_");
            }).toList();
            if (scripts.isEmpty()) {
                throw new IllegalArgumentException("sealed folder holds no check (*.sh excluding _ helpers): " + folder);
            }
            // A check that cannot run fails for every file, so it would hide every difference.
            for (Path script : scripts) {
                if (!Files.isExecutable(script)) {
                    throw new IllegalArgumentException("check is not executable (chmod +x, and start it with #!): " + script);
                }
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("cannot read sealed folder " + folder, exception);
        }
    }

    /** SHA-256 over each file's name, size and bytes, in name order; the first 8 bytes as hex. */
    private static SealedSetId hash(List<Path> files) throws IOException {
        try {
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
            return new SealedSetId(HexFormat.of().formatHex(digest.digest(), 0, 8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Refuses to run checks that differ from the ones the set id names. The id is taken when the run
     * starts and the checks run after ranking, which can be minutes later; a report carrying the old
     * id over edited scripts would claim evidence from checks that never ran.
     */
    private void requireUnchanged() {
        try {
            List<Path> files;
            try (var entries = Files.list(directory)) {
                files = entries.sorted().toList();
            }
            if (!hash(files).equals(setId)) {
                throw new IllegalStateException("sealed folder changed after the run started (set "
                        + setId.value() + "); re-run to check against the new set: " + directory);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("cannot re-read sealed folder " + directory, exception);
        }
    }

    @Override
    public SealedSetId setId() {
        return setId;
    }

    @Override
    public List<CheckEvidence> check(Path workflow) {
        requireUnchanged();
        Path absolute = workflow.toAbsolutePath();
        var commands = scripts.stream().map(script -> new CommandCheck(script.getFileName().toString(),
                List.of(script.toString(), absolute.toString()), timeout)).toList();
        var runner = new CommandCheckRunner(commands);
        return commands.stream().map(command -> {
            if (!Files.isRegularFile(absolute, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                return CheckEvidence.failed(command.name(), "missing workflow file, or a symlink: " + absolute);
            }
            var evidence = runner.runCheck(directory, command);
            return evidence.status() == CheckStatus.TIMED_OUT
                    ? CheckEvidence.failed(command.name(), evidence.summary()) : evidence;
        }).toList();
    }
}
