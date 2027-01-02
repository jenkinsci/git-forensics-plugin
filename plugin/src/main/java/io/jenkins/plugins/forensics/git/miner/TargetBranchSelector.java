package io.jenkins.plugins.forensics.git.miner;

import hudson.remoting.VirtualChannel;
import java.io.IOException;
import java.io.Serial;
import java.io.Serializable;
import java.util.Optional;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.jenkinsci.plugins.gitclient.RepositoryCallback;

/**
 * Finds the merge base of the current {@code HEAD} and the head of a target branch. The target branch is resolved
 * from the remote-tracking ref {@code refs/remotes/origin/<target>} first, then from the local ref
 * {@code refs/heads/<target>}.
 *
 * @author Michael Trimarchi
 */
class TargetBranchSelector implements RepositoryCallback<TargetBranchSelector.Result> {
    @Serial
    private static final long serialVersionUID = 1L;

    private final String targetBranch;

    TargetBranchSelector(final String targetBranch) {
        this.targetBranch = targetBranch;
    }

    @Override
    public Result invoke(final Repository repository, final VirtualChannel channel) throws IOException {
        var head = repository.resolve(Constants.HEAD);
        if (head == null) {
            return Result.noCommonAncestor();
        }
        var target = resolveTarget(repository);
        if (target.isEmpty()) {
            return Result.notFound();
        }
        try (var walk = new RevWalk(repository)) {
            walk.setRevFilter(RevFilter.MERGE_BASE);
            walk.markStart(walk.parseCommit(head));
            walk.markStart(walk.parseCommit(target.get()));
            var next = walk.next();
            if (next == null) {
                return Result.noCommonAncestor();
            }
            return Result.found(next.getName());
        }
    }

    private Optional<ObjectId> resolveTarget(final Repository repository) throws IOException {
        var candidates = new String[] {"refs/remotes/origin/" + targetBranch, "refs/heads/" + targetBranch};
        for (String candidate : candidates) {
            var resolved = repository.resolve(candidate);
            if (resolved != null) {
                return Optional.of(resolved);
            }
        }
        return Optional.empty();
    }

    /** The outcome of resolving the target branch and its merge base with {@code HEAD}. */
    static final class Result implements Serializable {
        @Serial
        private static final long serialVersionUID = 4128135498344971578L;

        private final boolean branchFound;
        private final String mergeBase;

        private Result(final boolean branchFound, final String mergeBase) {
            this.branchFound = branchFound;
            this.mergeBase = mergeBase;
        }

        static Result notFound() {
            return new Result(false, StringUtils.EMPTY);
        }

        static Result noCommonAncestor() {
            return new Result(true, StringUtils.EMPTY);
        }

        static Result found(final String mergeBase) {
            return new Result(true, mergeBase);
        }

        boolean isBranchFound() {
            return branchFound;
        }

        boolean hasMergeBase() {
            return StringUtils.isNotBlank(mergeBase);
        }

        String getMergeBase() {
            return mergeBase;
        }
    }
}
