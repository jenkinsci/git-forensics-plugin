package io.jenkins.plugins.forensics.git.miner;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.TreeStringBuilder;
import io.jenkins.plugins.forensics.miner.CommitDiffItem;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;

/**
 * Analyzes the new Git repository commits since a previous commit ID and creates {@link CommitDiffItem} instances for all
 * changes.
 *
 * @author Giulia Del Bravo
 * @author Ullrich Hafner
 */
class CommitAnalyzer {
    List<CommitDiffItem> run(
            final Repository repository,
            final Git git,
            final String latestCommitOfPreviousBuild,
            final FilteredLog logger)
            throws IOException, GitAPIException {
        List<RevCommit> newRevCommits =
                new CommitCollector().findAllCommits(repository, git, latestCommitOfPreviousBuild, logger);
        if (newRevCommits.isEmpty()) {
            logger.logInfo("No commits found since previous commit '%s'", latestCommitOfPreviousBuild);
        }
        logger.logInfo("Found %d commits", newRevCommits.size());

        var fileNameBuilder = new TreeStringBuilder();
        List<CommitDiffItem> commitsOfBuild = new ArrayList<>();
        for (int i = 0; i < newRevCommits.size(); i++) {
            var toTree =
                    createTreeIteratorToCompareTo(repository, newRevCommits, i, latestCommitOfPreviousBuild, logger);
            var commit = createFromRevCommit(newRevCommits.get(i));
            commitsOfBuild.addAll(
                    new DiffsCollector().getDiffsForCommit(repository, git, commit, toTree, fileNameBuilder, logger));
        }
        fileNameBuilder.dedup();

        return commitsOfBuild;
    }

    /**
     * Analyzes the commits that are reachable from HEAD but not from the specified baseline commit. Each commit is
     * compared with its parent, so the changes of the baseline are never part of the result.
     *
     * @param repository
     *         the repository to scan
     * @param git
     *         the Git API wrapper
     * @param baselineCommitId
     *         the ID of the baseline commit
     * @param logger
     *         the logger to use
     *
     * @return the changes of the commits since the baseline
     * @throws IOException
     *         if the commits cannot be read
     */
    List<CommitDiffItem> runSinceBaseline(
            final Repository repository, final Git git, final String baselineCommitId, final FilteredLog logger)
            throws IOException {
        List<RevCommit> commits = new CommitCollector().findCommitsSinceBaseline(repository, baselineCommitId, logger);
        logger.logInfo("Found %d commits (without merge commits) since '%s'", commits.size(), baselineCommitId);

        var fileNameBuilder = new TreeStringBuilder();
        List<CommitDiffItem> changes = new ArrayList<>();
        for (RevCommit commit : commits) {
            changes.addAll(new DiffsCollector()
                    .getDiffsForCommit(
                            repository,
                            git,
                            createFromRevCommit(commit),
                            createTreeIteratorForParent(commit, repository, logger),
                            fileNameBuilder,
                            logger));
        }
        fileNameBuilder.dedup();

        return changes;
    }

    private AbstractTreeIterator createTreeIteratorForParent(
            final RevCommit commit, final Repository repository, final FilteredLog logger) throws IOException {
        if (commit.getParentCount() == 0) {
            return new EmptyTreeIterator();
        }
        return createTreeIteratorFor(commit.getParent(0).getName(), repository, logger);
    }

    private CommitDiffItem createFromRevCommit(final RevCommit newCommit) {
        return new CommitDiffItem(newCommit.getName(), getAuthor(newCommit), newCommit.getCommitTime());
    }

    private String getAuthor(final RevCommit commit) {
        var author = commit.getAuthorIdent();
        if (author != null) {
            return Objects.toString(author.getEmailAddress(), author.getName());
        }
        var committer = commit.getCommitterIdent();
        if (committer != null) {
            return Objects.toString(committer.getEmailAddress(), committer.getName());
        }
        return StringUtils.EMPTY;
    }

    private AbstractTreeIterator createTreeIteratorToCompareTo(
            final Repository repository,
            final List<RevCommit> newCommits,
            final int index,
            final String latestCommitOfPreviousBuild,
            final FilteredLog logger)
            throws IOException {
        int compareIndex = index + 1;
        if (compareIndex < newCommits.size()) { // compare with another commit in the list
            return createTreeIteratorFor(newCommits.get(compareIndex).getName(), repository, logger);
        }
        if (StringUtils.isNotBlank(latestCommitOfPreviousBuild)) {
            return createTreeIteratorFor(latestCommitOfPreviousBuild, repository, logger);
        }
        return new EmptyTreeIterator();
    }

    static AbstractTreeIterator createTreeIteratorFor(
            final String commitId, final Repository repository, final FilteredLog logger) throws IOException {
        try (var walk = new RevWalk(repository)) {
            var resolve = repository.resolve(commitId);
            if (resolve == null) {
                logger.logError("No commit found with ID " + commitId);
                return new EmptyTreeIterator();
            }
            var commit = walk.parseCommit(resolve);
            var tree = walk.parseTree(commit.getTree().getId());

            var treeParser = new CanonicalTreeParser();
            try (var reader = repository.newObjectReader()) {
                treeParser.reset(reader, tree.getId());
            }
            walk.dispose();
            return treeParser;
        } catch (IOException e) {
            logger.logError("Could not create tree iterator for commit ID " + commitId, e);

            return new EmptyTreeIterator();
        }
    }
}
