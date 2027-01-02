package io.jenkins.plugins.forensics.git.miner;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import hudson.ExtensionList;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.BranchSpec;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.UserMergeOptions;
import hudson.plugins.git.extensions.GitSCMExtension;
import hudson.plugins.git.extensions.impl.PreBuildMerge;
import hudson.scm.SCM;
import io.jenkins.plugins.forensics.git.util.GitITest;
import io.jenkins.plugins.forensics.miner.CommitStatistics;
import io.jenkins.plugins.forensics.miner.CommitStatisticsBuildAction;
import java.io.IOException;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import jenkins.branch.BranchProperty;
import jenkins.branch.BranchSource;
import jenkins.branch.DefaultBranchPropertyStrategy;
import jenkins.plugins.git.GitSCMSource;
import jenkins.plugins.git.traits.BranchDiscoveryTrait;
import jenkins.scm.api.SCMHead;
import jenkins.scm.api.SCMHeadEvent;
import jenkins.scm.api.SCMHeadObserver;
import jenkins.scm.api.SCMRevision;
import jenkins.scm.api.SCMSource;
import jenkins.scm.api.SCMSourceCriteria;
import jenkins.scm.api.SCMSourceDescriptor;
import jenkins.scm.api.mixin.ChangeRequestSCMHead;
import org.jenkinsci.plugins.gitclient.MergeCommand;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.multibranch.WorkflowMultiBranchProject;
import org.junit.jupiter.api.Test;

/**
 * Tests that {@code gitDiffStat} uses the merge base with the target branch of a change request when no reference
 * build is configured.
 *
 * @author Michael Trimarchi
 */
@SuppressWarnings({"PMD.VariableDeclarationUsageDistance", "checkstyle:IllegalCatch"})
class GitDiffStatTargetBaselineITest extends GitITest {
    private static final String PIPELINE = "node { checkout scm; gitDiffStat() }";

    private static final String JENKINS_FILE = "Jenkinsfile";
    private static final String MAIN = "main";
    private static final String FEATURE = "feature";
    private static final String FEATURE_FILE = "feature.txt";
    private static final String MAIN_FILE = "main.txt";
    private static final String MAIN_EXTRA_FILE = "main-extra.txt";

    @Test
    void shouldUseTheTargetBranchOfAChangeRequest() {
        writeFile(JENKINS_FILE, PIPELINE);
        addFile(JENKINS_FILE);
        writeFile(INITIAL_FILE, "main content");
        commit("initial content");

        checkoutNewBranch(FEATURE);
        writeFile(INITIAL_FILE, "feature content");
        commit("feature changes");

        var project = createMultiBranchProject(createChangeRequestSource(MAIN, FEATURE, getHead(), false));

        buildProject(project);

        var featureBuild = buildAgain(getJob(project, FEATURE));
        assertThat(getConsoleLog(featureBuild))
                .contains(
                        "-> Detected a change request for target branch 'main'",
                        "-> Using target baseline",
                        "-> 1 commits with differences analyzed");
        assertThat(getStatistics(featureBuild))
                .hasCommitCount(1)
                .hasFilesCount(1)
                .hasAddedLines(1)
                .hasDeletedLines(1);
    }

    @Test
    void shouldUseMergedTargetCommitOfAChangeRequest() {
        writeFile(JENKINS_FILE, PIPELINE);
        addFile(JENKINS_FILE);
        writeFile(INITIAL_FILE, "initial");
        commit("initial content");

        checkoutNewBranch(FEATURE);
        writeFile(FEATURE_FILE, "feature");
        addFile(FEATURE_FILE);
        commit("feature changes");
        var featureCommit = getHead();

        checkout(MAIN);
        writeFile(MAIN_FILE, "main");
        addFile(MAIN_FILE);
        commit("main changes");
        writeFile(MAIN_EXTRA_FILE, "extra");
        addFile(MAIN_EXTRA_FILE);
        commit("more main changes");

        checkout(FEATURE);
        var project = createMultiBranchProject(createChangeRequestSource(MAIN, FEATURE, featureCommit, true));

        buildProject(project);

        var featureBuild = buildAgain(getJob(project, FEATURE));
        assertThat(getConsoleLog(featureBuild))
                .contains(
                        "-> Detected a change request for target branch 'main'",
                        "-> Using target commit",
                        "-> 1 commits with differences analyzed");
        assertThat(getStatistics(featureBuild))
                .hasCommitCount(1)
                .hasFilesCount(1)
                .hasAddedLines(1)
                .hasDeletedLines(0);
    }

    @Test
    void shouldReportTargetBranchThatHasNotBeenFetched() {
        writeFile(JENKINS_FILE, PIPELINE);
        addFile(JENKINS_FILE);
        writeFile(INITIAL_FILE, "initial");
        commit("initial content");

        checkoutNewBranch(FEATURE);
        writeFile(INITIAL_FILE, "feature");
        commit("feature changes");

        var project = createMultiBranchProject(createChangeRequestSource("missing", FEATURE, getHead(), false));

        buildProject(project);

        var featureBuild = buildAgain(getJob(project, FEATURE));
        assertThat(getConsoleLog(featureBuild))
                .contains(
                        "-> Detected a change request for target branch 'missing'",
                        "-> Target branch 'missing' has not been fetched");
    }

    private ChangeRequestSource createChangeRequestSource(
            final String targetBranch, final String branch, final String commit, final boolean mergeTarget) {
        var source =
                new ChangeRequestSource("file:///" + getGitRepositoryPath(), branch, targetBranch, commit, mergeTarget);
        source.setTraits(List.of(new BranchDiscoveryTrait()));
        return source;
    }

    private WorkflowMultiBranchProject createMultiBranchProject(final SCMSource source) {
        try {
            var project = createProject(WorkflowMultiBranchProject.class);
            var branchSource = new BranchSource(source);
            branchSource.setStrategy(new DefaultBranchPropertyStrategy(new BranchProperty[0]));
            project.getSourcesList().add(branchSource);
            for (SCMSource projectSource : project.getSCMSources()) {
                assertThat(project).isEqualTo(projectSource.getOwner());
            }
            return project;
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private void buildProject(final WorkflowMultiBranchProject project) {
        try {
            Objects.requireNonNull(project.scheduleBuild2(0)).getFuture().get();

            getJenkins().waitUntilNoActivity();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private WorkflowRun buildAgain(final WorkflowJob job) {
        try {
            return Objects.requireNonNull(job.scheduleBuild2(0)).get();
        } catch (Exception exception) {
            throw new AssertionError(exception);
        }
    }

    private WorkflowJob getJob(final WorkflowMultiBranchProject project, final String branch) {
        WorkflowJob job = project.getItem(branch);
        assertThat(job).as("job for branch %s", branch).isNotNull();

        return job;
    }

    private CommitStatistics getStatistics(final Run<?, ?> build) {
        var action = build.getAction(CommitStatisticsBuildAction.class);
        assertThat(action).as(getConsoleLog(build)).isNotNull();

        return action.getCommitStatistics();
    }

    /** A change request head that uses a plain branch as target. */
    private static class ChangeRequestHead extends SCMHead implements ChangeRequestSCMHead {
        @Serial
        private static final long serialVersionUID = 3207571815854569934L;

        private final SCMHead target;

        ChangeRequestHead(final String name, final String target) {
            super(name);

            this.target = new SCMHead(target);
        }

        @Override
        public SCMHead getTarget() {
            return target;
        }

        @Override
        public String getId() {
            return getName();
        }
    }

    /** An SCM source that provides a single change request head and builds the matching Git SCM. */
    private static class ChangeRequestSource extends GitSCMSource {
        private final String branch;
        private final String targetBranch;
        private final String commit;
        private final boolean mergeTarget;

        ChangeRequestSource(
                final String remote,
                final String branch,
                final String targetBranch,
                final String commit,
                final boolean mergeTarget) {
            super(remote);

            this.branch = branch;
            this.targetBranch = targetBranch;
            this.commit = commit;
            this.mergeTarget = mergeTarget;
        }

        @Override
        public SCMSourceDescriptor getDescriptor() {
            return ExtensionList.lookupSingleton(GitSCMSource.DescriptorImpl.class);
        }

        @Override
        protected void retrieve(
                final SCMSourceCriteria criteria,
                final SCMHeadObserver observer,
                final SCMHeadEvent<?> event,
                final TaskListener listener)
                throws IOException, InterruptedException {
            var head = new ChangeRequestHead(branch, targetBranch);
            observer.observe(head, new SCMRevisionImpl(head, commit));
        }

        @Override
        public SCM build(final SCMHead head, final SCMRevision revision) {
            List<GitSCMExtension> extensions = new ArrayList<>();
            if (mergeTarget) {
                var mergeOptions =
                        new UserMergeOptions("origin", targetBranch, null, MergeCommand.GitPluginFastForwardMode.NO_FF);
                extensions.add(new PreBuildMerge(mergeOptions));
            }
            return new GitSCM(
                    GitSCM.createRepoList(getRemote(), null), List.of(new BranchSpec(branch)), null, null, extensions);
        }
    }
}
