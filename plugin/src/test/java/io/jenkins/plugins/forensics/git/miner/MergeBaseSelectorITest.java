package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import io.jenkins.plugins.forensics.git.util.GitITest;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link MergeBaseSelector}.
 *
 * @author Michael Trimarchi
 */
@SuppressWarnings("PMD.VariableDeclarationUsageDistance")
class MergeBaseSelectorITest extends GitITest {
    @Test
    void shouldFindCorrectMergeBaseForDirectParent() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");
        var target = getHead();
        writeFileAsAuthorFoo("Second\n");
        var head = getHead();

        var mergeBase = createGitClient().withRepository(new MergeBaseSelector(target));

        assertThat(mergeBase).isEqualTo(target);
        assertThat(head).isNotEqualTo(target);
    }

    @Test
    void shouldFindCorrectMergeBaseForAncestor() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");
        writeFileAsAuthorFoo("Second\n");
        var target = getHead();
        writeFileAsAuthorFoo("Third\n");
        writeFileAsAuthorFoo("Fourth\n");
        var head = getHead();

        var mergeBase = createGitClient().withRepository(new MergeBaseSelector(target));

        assertThat(mergeBase).isEqualTo(target);
        assertThat(head).isNotEqualTo(target);
    }

    /** Verifies that the merge base of two diverged branches is the commit they were branched off from. */
    @Test
    void shouldFindCorrectMergeBaseForDivergedBranches() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");
        var branchPoint = getHead();

        checkoutNewBranch("feature");
        writeFileAsAuthorFoo("Feature\n");
        var featureHead = getHead();

        checkout(INITIAL_BRANCH);
        writeFileAsAuthorFoo("Main\n");
        var mainHead = getHead();

        var mergeBase = createGitClient().withRepository(new MergeBaseSelector(featureHead));

        assertThat(mergeBase).isEqualTo(branchPoint);
        assertThat(mainHead).isNotEqualTo(featureHead);
    }

    /** Verifies that an unknown commit is reported as missing baseline instead of failing. */
    @Test
    void shouldReturnEmptyStringForUnknownCommit() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");

        var mergeBase =
                createGitClient().withRepository(new MergeBaseSelector("1234567890123456789012345678901234567890"));

        assertThat(mergeBase).isEmpty();
    }

    /** Verifies that unrelated histories are reported as missing common ancestor instead of the target commit. */
    @Test
    void shouldReturnEmptyStringWhenThereIsNoCommonAncestor() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");
        git("checkout", "--orphan", "orphan");
        git("rm", "-rf", ".");
        writeFileAsAuthorFoo("Orphan\n");
        var orphanCommit = getHead();
        checkout(INITIAL_BRANCH);

        var mergeBase = createGitClient().withRepository(new MergeBaseSelector(orphanCommit));

        assertThat(mergeBase).isEmpty();
    }
}
