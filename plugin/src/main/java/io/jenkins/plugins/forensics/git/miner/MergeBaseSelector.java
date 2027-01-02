package io.jenkins.plugins.forensics.git.miner;

import hudson.remoting.VirtualChannel;
import java.io.IOException;
import java.io.Serial;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.jenkinsci.plugins.gitclient.RepositoryCallback;

/**
 * Finds as good common ancestors as possible for a merge.
 *
 * @author Ullrich Hafner
 * @see <a href="https://git-scm.com/docs/git-merge-base">Git git-merge-base command</a>
 */
class MergeBaseSelector implements RepositoryCallback<String> {
    @Serial
    private static final long serialVersionUID = 163631519980916591L;

    private final String latestCommit;

    MergeBaseSelector(final String latestCommit) {
        this.latestCommit = latestCommit;
    }

    @Override
    public String invoke(final Repository repository, final VirtualChannel virtualChannel) throws IOException {
        var head = repository.resolve(Constants.HEAD);
        if (head == null) {
            return "";
        }

        var target = repository.resolve(latestCommit);
        if (target == null) {
            return "";
        }

        try (var walk = new RevWalk(repository)) {
            RevCommit headCommit;
            RevCommit targetCommit;
            try {
                headCommit = walk.parseCommit(head);
                targetCommit = walk.parseCommit(target);
            } catch (MissingObjectException exception) {
                return "";
            }

            walk.setRevFilter(RevFilter.MERGE_BASE);
            walk.markStart(headCommit);
            walk.markStart(targetCommit);

            var next = walk.next();
            if (next == null) {
                return "";
            }
            return next.getId().getName();
        }
    }
}
