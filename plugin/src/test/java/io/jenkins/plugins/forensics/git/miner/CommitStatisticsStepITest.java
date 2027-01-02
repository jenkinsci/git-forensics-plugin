package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import hudson.EnvVars;
import hudson.Launcher;
import hudson.model.Run;
import hudson.plugins.git.BranchSpec;
import hudson.util.StreamTaskListener;
import io.jenkins.plugins.forensics.git.util.GitITest;
import io.jenkins.plugins.forensics.miner.CommitStatisticsBuildAction;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests the {@link CommitStatisticsStep} with a baseline recorded by a Gerrit collection.
 *
 * @author Michael Trimarchi
 */
@SuppressWarnings("PMD.VariableDeclarationUsageDistance")
class CommitStatisticsStepITest extends GitITest {
    private static final String FEATURE = "feature";
    private static final String FEATURE_FILE = "feature.txt";
    private static final String MAIN_FILE = "main.txt";

    @Test
    void shouldComputeDiffStatisticsSinceTheCollectedBaseline() throws Exception {
        writeFileAsAuthorFoo("First\n");
        var mergeBase = getHead();

        checkoutNewBranch(FEATURE);
        writeFile(FEATURE_FILE, "Change\n");
        addFile(FEATURE_FILE);
        commit("Add the change");
        var featureCommit = getHead();

        checkout(INITIAL_BRANCH);
        writeFile(MAIN_FILE, "Main\n");
        addFile(MAIN_FILE);
        commit("Target branch moved");

        checkout(FEATURE);

        var job = createFreeStyleProject();
        var scm = createGitScm("file:///" + getGitRepositoryPath(), List.of(new BranchSpec(FEATURE)));
        job.setScm(scm);
        Run<?, ?> run = buildSuccessfully(job);
        run.addAction(createCollectedBuildData(run, featureCommit, mergeBase, getRepositoryUrl(scm)));

        try (var listener = StreamTaskListener.fromStdout()) {
            new CommitStatisticsStep()
                    .perform(run, getWorkspace(job), new EnvVars(), new Launcher.LocalLauncher(listener), listener);
        }

        var action = run.getAction(CommitStatisticsBuildAction.class);
        assertThat(action).as(getConsoleLog(run)).isNotNull();
        assertThat(action.getCommitStatistics())
                .hasCommitCount(1)
                .hasFilesCount(1)
                .hasAddedLines(1)
                .hasDeletedLines(0);
    }
}
