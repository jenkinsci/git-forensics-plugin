package io.jenkins.plugins.forensics.git.miner;

import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.forensics.git.util.AbstractRepositoryCallback;
import io.jenkins.plugins.forensics.git.util.RemoteResultWrapper;
import io.jenkins.plugins.forensics.miner.CommitDiffItem;
import java.io.IOException;
import java.io.Serial;
import java.util.ArrayList;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Repository;

/**
 * Analyzes all commits that are reachable from HEAD but not from a specified baseline commit. Each commit is compared
 * with its parent. Merge commits are skipped since the merged commits are analyzed on their own: this is the same
 * result as in {@code git log --no-merges --numstat HEAD ^baseline}.
 *
 * @author Ullrich Hafner
 * @see RepositoryStatisticsCallback
 */
@SuppressWarnings("PMD.LooseCoupling")
class CommitStatisticsCallback extends AbstractRepositoryCallback<RemoteResultWrapper<ArrayList<CommitDiffItem>>> {
    @Serial
    private static final long serialVersionUID = -2874093515380637217L;

    private final String baselineCommitId;

    CommitStatisticsCallback(final String baselineCommitId) {
        super();

        this.baselineCommitId = baselineCommitId;
    }

    @Override
    public RemoteResultWrapper<ArrayList<CommitDiffItem>> invoke(
            final Repository repository, final VirtualChannel channel) {
        ArrayList<CommitDiffItem> commits = new ArrayList<>();
        RemoteResultWrapper<ArrayList<CommitDiffItem>> wrapper =
                new RemoteResultWrapper<>(commits, "Errors while computing the commit statistics:");

        try (var git = new Git(repository)) {
            commits.addAll(new CommitAnalyzer().runSinceBaseline(repository, git, baselineCommitId, wrapper));
        } catch (IOException exception) {
            wrapper.logException(exception, "Can't analyze commits for the repository " + repository.getIdentifier());
        }

        return wrapper;
    }
}
