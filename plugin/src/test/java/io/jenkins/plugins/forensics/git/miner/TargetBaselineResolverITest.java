package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.Result;
import hudson.plugins.git.Branch;
import hudson.plugins.git.Revision;
import hudson.plugins.git.util.Build;
import hudson.plugins.git.util.BuildData;
import hudson.plugins.git.util.MergeRecord;
import io.jenkins.plugins.forensics.git.util.GitITest;
import java.io.IOException;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.Test;

/**
 * Tests the resolution of the target baseline from the Git build data of a Gerrit collection and from a change request
 * head.
 *
 * @author Michael Trimarchi
 */
@SuppressWarnings("PMD.VariableDeclarationUsageDistance")
class TargetBaselineResolverITest extends GitITest {
    private static final String FEATURE = "feature";
    private static final String FEATURE_FILE = "feature.txt";
    private static final String MAIN_FILE = "main.txt";
    private static final String UNRELATED_URL = "ssh://review.example.com:29418/other/project";

    @Test
    void shouldUseTheMarkedCommitOfTheCollectedBuildData() throws IOException, InterruptedException {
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
        var targetHead = getHead();

        checkout(FEATURE);

        var scm = createScm();
        var run = buildSuccessfully(createFreeStyleProject());
        run.addAction(createCollectedBuildData(run, targetHead, featureCommit, UNRELATED_URL));
        run.addAction(createCollectedBuildData(run, featureCommit, mergeBase, getRepositoryUrl(scm)));

        var logger = new FilteredLog(StringUtils.EMPTY);
        var resolver = new TargetBaselineResolver(createGitClient(), run, scm, logger);

        assertThat(resolver.resolve()).contains(mergeBase);
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message).contains("Using baseline '%s'".formatted(mergeBase)));
        assertThat(targetHead).isNotEqualTo(mergeBase);
    }

    @Test
    void shouldUseDifferingBranchOfBuildDataAsTargetHead() throws IOException, InterruptedException {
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
        var targetHead = getHead();

        checkout(FEATURE);

        var scm = createScm();
        var run = buildSuccessfully(createFreeStyleProject());
        var buildData = new BuildData();
        buildData.addRemoteUrl(getRepositoryUrl(scm));
        var builtRevision = new Revision(ObjectId.fromString(featureCommit));
        builtRevision.setBranches(List.of(new Branch("origin/" + INITIAL_BRANCH, ObjectId.fromString(targetHead))));
        buildData.saveBuild(new Build(
                new Revision(ObjectId.fromString(featureCommit)), builtRevision, run.getNumber(), Result.SUCCESS));
        run.addAction(buildData);

        var logger = new FilteredLog(StringUtils.EMPTY);
        var resolver = new TargetBaselineResolver(createGitClient(), run, scm, logger);

        assertThat(resolver.resolve()).contains(mergeBase);
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message).contains("Detected target branch head"));
    }

    /**
     * Verifies the baseline of a real Gerrit build that has been collected by the {@code collectGit} step of the
     * Git Collect plugin. The values are taken from build 323 of the {@code travelSmartVerifier} job: the built
     * revision is the patchset commit {@code 52922f2} and the marked revision is its common ancestor
     * {@code eeca60b5} with the target branch. The branch name of the built revision is the marked commit, as
     * written by the {@code GitScanner} of the Git Collect plugin.
     *
     * @see <a href="https://github.com/jenkinsci/git-collect-plugin">Git Collect plugin</a>
     */
    @Test
    void shouldUseTheBaselineOfARealGerritCollectGitBuildData() throws IOException, InterruptedException {
        var scm = createGitScm(
                "ssh://jenkins-builder-amarula@gerrit-review.amarulasolutions.com:29418/amarula-app/travel-smart",
                List.of());
        var run = buildSuccessfully(createFreeStyleProject());
        var buildData = new BuildData();
        buildData.addRemoteUrl(
                "ssh://jenkins-builder-amarula@gerrit-review.amarulasolutions.com:29418/amarula-app/travel-smart");
        var builtRevision = new Revision(ObjectId.fromString("52922f2560891869024b1a790be9b4134aa095ca"));
        builtRevision.setBranches(List.of(new Branch(
                "eeca60b5f4c7548d4ecacb8b2a4eba0e868d62fa",
                ObjectId.fromString("eeca60b5f4c7548d4ecacb8b2a4eba0e868d62fa"))));
        buildData.saveBuild(new Build(
                new Revision(ObjectId.fromString("eeca60b5f4c7548d4ecacb8b2a4eba0e868d62fa")),
                builtRevision,
                323,
                Result.SUCCESS));
        run.addAction(buildData);

        var logger = new FilteredLog(StringUtils.EMPTY);
        var resolver = new TargetBaselineResolver(createGitClient(), run, scm, logger);

        assertThat(resolver.resolve()).isEmpty();
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message)
                        .contains("Baseline 'eeca60b5f4c7548d4ecacb8b2a4eba0e868d62fa' recorded by the SCM"));
    }

    @Test
    void shouldUseMergedTargetCommitOfMergeBuild() throws IOException, InterruptedException {
        writeFileAsAuthorFoo("First\n");
        var branchPoint = getHead();

        checkoutNewBranch(FEATURE);
        writeFile(FEATURE_FILE, "Change\n");
        addFile(FEATURE_FILE);
        commit("Add the change");
        var featureCommit = getHead();

        checkout(INITIAL_BRANCH);
        writeFile(MAIN_FILE, "Main\n");
        addFile(MAIN_FILE);
        commit("Target branch moved");
        var targetHead = getHead();

        checkout(FEATURE);
        mergeWithoutFastForwarding(INITIAL_BRANCH);
        var mergeCommit = getHead();

        var scm = createScm();
        var run = buildSuccessfully(createFreeStyleProject());
        run.addAction(createCollectedBuildData(run, mergeCommit, featureCommit, getRepositoryUrl(scm)));
        run.addAction(new MergeRecord("origin/" + INITIAL_BRANCH, targetHead));

        var logger = new FilteredLog(StringUtils.EMPTY);
        var resolver = new TargetBaselineResolver(createGitClient(), run, scm, logger);

        assertThat(resolver.resolve()).contains(targetHead);
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message).contains("Using target commit '%s'".formatted(targetHead)));
        assertThat(branchPoint).isNotEqualTo(targetHead);
    }
}
