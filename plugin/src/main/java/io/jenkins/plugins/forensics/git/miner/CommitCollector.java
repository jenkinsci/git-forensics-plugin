package io.jenkins.plugins.forensics.git.miner;

import edu.hm.hafner.util.FilteredLog;
import java.io.IOException;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import one.util.streamex.StreamEx;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;

/**
 * Collects all commits for a git repository up to a given commit ID. The collected commits will be sorted ascending,
 * i.e., the list starts with the given commit ID up to the current HEAD.
 *
 * @author Giulia Del Bravo
 * @author Ullrich Hafner
 */
class CommitCollector {
    List<RevCommit> findAllCommits(
            final Repository repository, final Git git, final String latestCommitId, final FilteredLog logger)
            throws IOException, GitAPIException {
        var head = repository.resolve(Constants.HEAD);
        if (head == null) {
            logger.logError("No HEAD commit found in " + repository);
            return Collections.emptyList();
        }
        Iterator<RevCommit> commits = git.log().add(head).call().iterator();

        return StreamEx.of(commits)
                .takeWhile(commit -> !latestCommitId.equals(commit.getName()))
                .toList();
    }

    /**
     * Finds all commits that are reachable from HEAD but not from the specified baseline commit. In contrast to
     * {@link #findAllCommits(Repository, Git, String, FilteredLog)} the result is also correct if the history contains
     * merges. The merge commits themselves are not part of the result.
     *
     * @param repository
     *         the repository to scan
     * @param baselineCommitId
     *         the ID of the baseline commit
     * @param logger
     *         the logger to use
     *
     * @return the commits since the baseline
     * @throws IOException
     *         if the commits cannot be read, e.g., if the baseline commit does not exist anymore
     */
    List<RevCommit> findCommitsSinceBaseline(
            final Repository repository, final String baselineCommitId, final FilteredLog logger) throws IOException {
        var head = repository.resolve(Constants.HEAD);
        if (head == null) {
            logger.logError("No HEAD commit found in " + repository);
            return Collections.emptyList();
        }
        var baseline = repository.resolve(baselineCommitId);
        if (baseline == null) {
            logger.logError("No commit found with ID " + baselineCommitId);
            return Collections.emptyList();
        }

        try (var walk = new RevWalk(repository)) {
            walk.setRevFilter(RevFilter.NO_MERGES);
            walk.markStart(walk.parseCommit(head));
            walk.markUninteresting(walk.parseCommit(baseline));

            return StreamEx.of(walk.iterator()).toList();
        }
    }
}
