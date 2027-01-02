package io.jenkins.plugins.forensics.git.util;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.EnvironmentContributingAction;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.Branch;
import hudson.plugins.git.Revision;
import hudson.plugins.git.extensions.impl.RelativeTargetDirectory;
import hudson.plugins.git.util.Build;
import hudson.plugins.git.util.BuildData;
import java.io.File;
import java.util.Collections;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the class {@link GitRepositoryValidator}.
 *
 * @author Michael Trimarchi
 */
class GitRepositoryValidatorITest extends GitITest {
    private static final String COMMIT_OF_ANOTHER_REPOSITORY = "1234567890123456789012345678901234567890";

    /**
     * Verifies that only the inspected working tree decides whether a repository can be analyzed. A build that collects
     * several repositories puts the commit of one of them into the {@code GIT_COMMIT} variable of the build
     * environment, so a working tree that does not contain this commit is still a valid repository.
     */
    @Test
    void shouldIgnoreTheCollectedCommitOfAnotherRepository() {
        var run = buildSuccessfully(createFreeStyleProject());
        run.addAction(new ForeignCommit());

        var logger = new FilteredLog(StringUtils.EMPTY);
        var workTree = new FilePath(new File(getGitRepositoryPath()));
        var validator = new GitRepositoryValidator(
                createGitScm("file:///" + getGitRepositoryPath(), Collections.emptyList()),
                run,
                workTree,
                TaskListener.NULL,
                logger);

        assertThat(validator.isFullGitRepository()).isTrue();
        assertThat(logger.getErrorMessages()).isEmpty();
    }

    /**
     * Verifies that a directory of the SCM that is not part of the inspected working tree is ignored. Such a directory
     * is left over from a configuration that points to the workspace of another agent: the code of a build that is
     * collected on several agents is then checked out relative to the workspace of each of them.
     */
    @Test
    void shouldIgnoreTheDirectoryOfAnotherAgent() {
        var run = buildSuccessfully(createFreeStyleProject());
        var scm = createGitScm("file:///" + getGitRepositoryPath(), Collections.emptyList());
        scm.getExtensions().add(new RelativeTargetDirectory("/Users/jenkins/workspace/travel-smart"));

        var logger = new FilteredLog(StringUtils.EMPTY);
        var validator = new GitRepositoryValidator(
                scm, run, new FilePath(new File(getGitRepositoryPath())), TaskListener.NULL, logger);

        assertThat(validator.isFullGitRepository()).isTrue();
        assertThat(logger.getInfoMessages())
                .anySatisfy(message ->
                        assertThat(message).contains("Ignoring directory").contains("/Users"));
    }

    @Test
    void shouldRejectRecordedCommitOfAnotherRepository() {
        var run = buildSuccessfully(createFreeStyleProject());
        var scm = createGitScm("file:///" + getGitRepositoryPath(), Collections.emptyList());
        var buildData = new BuildData();
        buildData.addRemoteUrl(scm.getRepositories().get(0).getURIs().get(0).toString());
        var commit = ObjectId.fromString(COMMIT_OF_ANOTHER_REPOSITORY);
        var builtRevision = new Revision(commit);
        builtRevision.setBranches(List.of(new Branch(COMMIT_OF_ANOTHER_REPOSITORY, commit)));
        buildData.saveBuild(new Build(new Revision(commit), builtRevision, run.getNumber(), Result.SUCCESS));
        run.addAction(buildData);

        var logger = new FilteredLog(StringUtils.EMPTY);
        var validator = new GitRepositoryValidator(
                scm, run, new FilePath(new File(getGitRepositoryPath())), TaskListener.NULL, logger);

        assertThat(validator.isFullGitRepository()).isFalse();
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message).contains(COMMIT_OF_ANOTHER_REPOSITORY));
    }

    @Test
    void shouldKeepExistingDirectoryOfScm(@TempDir final File workTreeDirectory) {
        var run = buildSuccessfully(createFreeStyleProject());
        var scm = createGitScm("file:///" + getGitRepositoryPath(), Collections.emptyList());
        scm.getExtensions().add(new RelativeTargetDirectory(getGitRepositoryPath()));

        var logger = new FilteredLog(StringUtils.EMPTY);
        var validator =
                new GitRepositoryValidator(scm, run, new FilePath(workTreeDirectory), TaskListener.NULL, logger);

        assertThat(validator.isFullGitRepository()).isTrue();
        assertThat(logger.getInfoMessages()).noneMatch(message -> message.contains("Ignoring directory"));
    }

    /** Contributes the commit of another repository to the environment of the build. */
    private static class ForeignCommit implements EnvironmentContributingAction {
        @Override
        public void buildEnvironment(final Run<?, ?> build, final EnvVars env) {
            env.put("GIT_COMMIT", COMMIT_OF_ANOTHER_REPOSITORY);
        }

        @Override
        public String getIconFileName() {
            return null;
        }

        @Override
        public String getDisplayName() {
            return null;
        }

        @Override
        public String getUrlName() {
            return null;
        }
    }
}
