package com.dreamthought.saaa.adapters.git;

import com.dreamthought.saaa.deterministic.RealisedTreeIdentity;
import com.dreamthought.saaa.deterministic.TidyText;
import com.dreamthought.saaa.deterministic.TreeIdentity;
import com.dreamthought.saaa.domain.Candidate;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;

/**
 * Identifies a candidate by the files its commit holds, independent of proposal ids, commit
 * metadata and uncommitted worktree edits.
 *
 * <p>Every candidate commit also carries its own audit envelope under {@code .saaa/candidates/},
 * which names the candidate and so differs between any two candidates. The envelope stays in the
 * commit, because it is the durable record of why the candidate exists; it is left out of the
 * identity instead. Everything else in the tree counts: each path, its mode and its content id, in
 * Git's own path order, hashed with SHA-256.
 *
 * <p>Two ids come out (CHG-037). The exact id uses each file's blob id. The tidied id uses, for a
 * text file, the SHA-256 of its {@link TidyText tidied} bytes, and for a binary file its blob id; it
 * decides duplicates, and the exact id records whether a duplicate needed tidying.
 */
public final class GitRealisedTreeIdentity implements RealisedTreeIdentity {
    public static final String AUDIT_ENVELOPE_DIRECTORY = ".saaa/candidates/";

    @Override
    public TreeIdentity treeOf(Candidate candidate) {
        Objects.requireNonNull(candidate, "candidate");
        try (var repository = GitRepositoryRevision.open(candidate.worktreePath());
             var walk = new RevWalk(repository);
             var tree = new TreeWalk(repository)) {
            tree.addTree(walk.parseCommit(repository.resolve(candidate.commitSha())).getTree());
            tree.setRecursive(true);
            var exact = MessageDigest.getInstance("SHA-256");
            var content = MessageDigest.getInstance("SHA-256");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            while (tree.next()) {
                String path = tree.getPathString();
                if (path.startsWith(AUDIT_ENVELOPE_DIRECTORY)) {
                    continue;
                }
                // Git paths cannot contain NUL, but can contain newlines and arbitrary bytes.
                String id = tree.getObjectId(0).name();
                update(exact, tree, id);
                // Only file contents are tidied. A symlink is a blob too, but its bytes are a path, and
                // a path with a trailing space is a different path.
                if (tree.getFileMode(0) == FileMode.REGULAR_FILE || tree.getFileMode(0) == FileMode.EXECUTABLE_FILE) {
                    byte[] bytes = repository.open(tree.getObjectId(0)).getBytes();
                    id = TidyText.tidiedText(bytes)
                            .map(text -> HexFormat.of().formatHex(content.digest(text)))
                            .orElse(id);
                }
                update(digest, tree, id);
            }
            return new TreeIdentity(HexFormat.of().formatHex(digest.digest()), HexFormat.of().formatHex(exact.digest()));
        } catch (IOException | NoSuchAlgorithmException | RuntimeException exception) {
            throw new IllegalStateException("failed to read realised tree for " + candidate.id(), exception);
        }
    }

    private static void update(MessageDigest digest, TreeWalk tree, String id) {
        digest.update(tree.getFileMode(0).toString().getBytes(StandardCharsets.US_ASCII));
        digest.update((byte) 0);
        digest.update(id.getBytes(StandardCharsets.US_ASCII));
        digest.update((byte) 0);
        digest.update(tree.getRawPath());
        digest.update((byte) 0);
    }
}
