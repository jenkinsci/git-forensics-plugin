package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import io.jenkins.plugins.forensics.git.util.GitITest;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link TargetBranchSelector}.
 *
 * @author Michael Trimarchi
 */
@SuppressWarnings("PMD.VariableDeclarationUsageDistance")
class TargetBranchSelectorITest extends GitITest {
    @Test
    void shouldFindMergeBaseOfHeadAndTargetBranch() throws IOException, InterruptedException {
        var base = getHead();

        checkoutNewBranch("target");
        checkout(INITIAL_BRANCH);

        writeFileAsAuthorFoo("First\n");
        var head = getHead();

        var result = select("target");

        assertThat(result.isBranchFound()).isTrue();
        assertThat(result.hasMergeBase()).isTrue();
        assertThat(result.getMergeBase()).isEqualTo(base);
        assertThat(head).isNotEqualTo(base);
    }

    @Test
    void shouldPreferRemoteTargetBranchOverLocalBranch() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("Base\n");
        var base = getHead();

        checkoutNewBranch("target");
        writeFileAsAuthorFoo("Target\n");
        var targetHead = getHead();

        checkout(INITIAL_BRANCH);
        writeFileAsAuthorFoo("Main\n");
        var mainHead = getHead();

        git("update-ref", "refs/remotes/origin/target", targetHead);
        git("branch", "-f", "target", mainHead);

        var result = select("target");

        assertThat(result.isBranchFound()).isTrue();
        assertThat(result.getMergeBase()).isEqualTo(base);
    }

    @Test
    void shouldReportMissingTargetBranch() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");

        var result = select("missing");

        assertThat(result.isBranchFound()).isFalse();
        assertThat(result.hasMergeBase()).isFalse();
    }

    @Test
    void shouldReportTargetBranchWithoutCommonAncestor() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("Main\n");
        git("checkout", "--orphan", "orphan");
        git("rm", "-rf", ".");
        writeFileAsAuthorFoo("Orphan\n");
        checkout(INITIAL_BRANCH);

        var result = select("orphan");

        assertThat(result.isBranchFound()).isTrue();
        assertThat(result.hasMergeBase()).isFalse();
    }

    private TargetBranchSelector.Result select(final String targetBranch) throws IOException, InterruptedException {
        return createGitClient().withRepository(new TargetBranchSelector(targetBranch));
    }
}
