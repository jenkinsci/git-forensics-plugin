package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;
import static org.mockito.Mockito.*;

import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.forensics.git.util.GitITest;
import io.jenkins.plugins.forensics.git.util.RemoteResultWrapper;
import io.jenkins.plugins.forensics.miner.CommitDiffItem;
import io.jenkins.plugins.forensics.miner.CommitStatistics;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand.FastForwardMode;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link CommitStatisticsCallback}.
 *
 * @author Ullrich Hafner
 */
class CommitStatisticsCallbackITest extends GitITest {
    private static final String FEATURE = "feature";
    private static final String TARGET_FILE = "target.txt";
    private static final Instant START = Instant.parse("2030-01-01T10:00:00Z");

    /**
     * Verifies that all commits of a feature branch are found if a newer commit of the target branch has been merged.
     *
     * <pre>
     * {@code
     * M:  [I] ----------- [T]
     *       \               \
     *   F:  [Foo] - [Bar] - [Merge]}
     * </pre>
     */
    @Test
    @Issue("https://github.com/jenkinsci/git-forensics-plugin/issues/1371")
    void shouldFindCommitsThatAreOlderThanMergedBaseline() {
        runTest((repository, git) -> {
            checkoutNewBranch(FEATURE);
            commitFile(git, ADDITIONAL_FILE, "1\n2\n", FOO_EMAIL, 1);
            commitFile(git, ADDITIONAL_FILE, "1\n2\n3\n", BAR_EMAIL, 2);
            var target = commitToTarget(git, 3);
            mergeTarget(git);

            verifyFeatureCommits(repository, target);
        });
    }

    /** Verifies that changes of the target branch are not counted if the commits of both branches are interleaved. */
    @Test
    @Issue("https://github.com/jenkinsci/git-forensics-plugin/issues/1371")
    void shouldIgnoreChangesOfBaselineIfCommitsAreInterleaved() {
        runTest((repository, git) -> {
            checkoutNewBranch(FEATURE);
            commitFile(git, ADDITIONAL_FILE, "1\n2\n", FOO_EMAIL, 1);
            var target = commitToTarget(git, 2);
            commitFile(git, ADDITIONAL_FILE, "1\n2\n3\n", BAR_EMAIL, 3);
            mergeTarget(git);

            verifyFeatureCommits(repository, target);
        });
    }

    /** Verifies that there are no changes if HEAD is the baseline. */
    @Test
    void shouldFindNoCommitsIfHeadIsBaseline() {
        runTest((repository, git) -> {
            var result = analyze(repository, getHead());

            assertThat(result.getResult()).isEmpty();
            assertThat(result.getErrorMessages()).isEmpty();
        });
    }

    /** Verifies that an error is reported if the baseline does not exist (anymore). */
    @Test
    void shouldReportErrorIfBaselineDoesNotExist() {
        runTest((repository, git) -> {
            var missingCommit = analyze(repository, "1234567890123456789012345678901234567890");
            assertThat(missingCommit.getResult()).isEmpty();
            assertThat(missingCommit.getErrorMessages()).isNotEmpty();

            var missingReference = analyze(repository, "does-not-exist");
            assertThat(missingReference.getResult()).isEmpty();
            assertThat(missingReference.getErrorMessages()).contains("No commit found with ID does-not-exist");
        });
    }

    private void verifyFeatureCommits(final Repository repository, final RevCommit target) {
        var result = analyze(repository, target.getName());

        assertThat(result.getErrorMessages()).isEmpty();
        assertThat(result.getResult())
                .extracting(CommitDiffItem::getNewPath)
                .containsExactly(ADDITIONAL_FILE, ADDITIONAL_FILE);
        assertThat(new CommitStatistics(result.getResult()))
                .hasCommitCount(2)
                .hasAuthorCount(2)
                .hasFilesCount(1)
                .hasAddedLines(3)
                .hasDeletedLines(0);
    }

    private RemoteResultWrapper<ArrayList<CommitDiffItem>> analyze(final Repository repository, final String baseline) {
        return new CommitStatisticsCallback(baseline).invoke(repository, mock(VirtualChannel.class));
    }

    private RevCommit commitToTarget(final Git git, final int hours) {
        checkout(INITIAL_BRANCH);
        var target = commitFile(git, TARGET_FILE, "a\nb\nc\nd\n", FOO_EMAIL, hours);
        checkout(FEATURE);
        return target;
    }

    private void mergeTarget(final Git git) {
        try {
            var author = createPerson("merger@jenkins.io", 4);
            var merge = git.merge()
                    .include(git.getRepository().resolve(INITIAL_BRANCH))
                    .setFastForward(FastForwardMode.NO_FF)
                    .setCommit(false)
                    .call();
            assertThat(merge.getMergeStatus().isSuccessful()).isTrue();
            assertThat(git.commit()
                            .setSign(false)
                            .setMessage("Merge")
                            .setAuthor(author)
                            .setCommitter(author)
                            .call()
                            .getParentCount())
                    .isEqualTo(2);
        } catch (IOException | GitAPIException exception) {
            throw new AssertionError(exception); // GitITest#runTest ignores GitAPIExceptions
        }
    }

    /**
     * Commits a file at a specific time. The order of the commits in the Git log depends on this time.
     *
     * @param git
     *         the Git API wrapper
     * @param fileName
     *         the name of the file
     * @param content
     *         the content of the file
     * @param email
     *         the email of the author
     * @param hours
     *         the commit time, in hours since the start of the test history
     *
     * @return the created commit
     */
    private RevCommit commitFile(
            final Git git, final String fileName, final String content, final String email, final int hours) {
        writeFile(fileName, content);
        var author = createPerson(email, hours);
        try {
            git.add().addFilepattern(fileName).call();
            return git.commit()
                    .setSign(false)
                    .setMessage("Change " + fileName)
                    .setAuthor(author)
                    .setCommitter(author)
                    .call();
        } catch (GitAPIException exception) {
            throw new AssertionError(exception); // GitITest#runTest ignores GitAPIExceptions
        }
    }

    private PersonIdent createPerson(final String email, final int hours) {
        return new PersonIdent(email, email, START.plusSeconds(hours * 3600L), ZoneOffset.UTC);
    }
}
