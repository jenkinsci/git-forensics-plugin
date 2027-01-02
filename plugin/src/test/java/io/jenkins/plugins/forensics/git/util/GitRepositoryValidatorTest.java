package io.jenkins.plugins.forensics.git.util;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.Saveable;
import hudson.model.TaskListener;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.Revision;
import hudson.plugins.git.extensions.impl.CloneOption;
import hudson.plugins.git.util.Build;
import hudson.plugins.git.util.BuildData;
import hudson.scm.NullSCM;
import hudson.scm.SCM;
import hudson.util.DescribableList;
import java.io.File;
import java.io.IOException;
import java.util.List;
import org.assertj.core.util.Lists;
import org.eclipse.jgit.lib.ObjectId;
import org.jenkinsci.plugins.gitclient.GitClient;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link GitRepositoryValidator}.
 *
 * @author Akash Manna
 */
class GitRepositoryValidatorTest {
    private static final TaskListener NULL_LISTENER = TaskListener.NULL;
    private static final String PROJECT_COMMIT = "28af63def44286729e3b19b03464d100fd1d0587";
    private static final String LIBRARY_COMMIT = "a6d0ef09ab3c418e370449a884da99b8190ae950";

    @Test
    void isGitRepositoryShouldReturnFalseForNonGitScm() {
        var logger = createLogger();
        var validator = new GitRepositoryValidator(new NullSCM(), null, createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isGitRepository()).isFalse();
        assertThat(logger.getInfoMessages()).contains("SCM 'hudson.scm.NullSCM' is not of type GitSCM");
    }

    @Test
    void isGitRepositoryShouldReturnTrueForNonShallowGit() throws IOException, InterruptedException {
        GitSCM gitSCM = createNonShallowGitScm();
        Run<?, ?> run = mock(Run.class);
        var envVars = new EnvVars();
        when(run.getEnvironment(NULL_LISTENER)).thenReturn(envVars);
        var workspace = createWorkTree();
        GitClient gitClient = mock(GitClient.class);
        when(gitSCM.createClient(NULL_LISTENER, envVars, run, workspace)).thenReturn(gitClient);
        when(gitClient.revParse(anyString())).thenReturn(mock(ObjectId.class));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, run, workspace, NULL_LISTENER, logger);

        assertThat(validator.isGitRepository()).isTrue();
        assertThat(logger.getInfoMessages()).doesNotContain(GitRepositoryValidator.INFO_SHALLOW_CLONE);
        assertThat(logger.getInfoMessages()).doesNotContain(GitRepositoryValidator.INFO_SHALLOW_CLONE_COMMIT_RECORDING);
    }

    @Test
    void isGitRepositoryShouldRejectRecordedCommitThatIsNotInWorkTree() throws IOException, InterruptedException {
        GitSCM gitSCM = createNonShallowGitScm();
        var buildData = createBuildData(PROJECT_COMMIT);
        var environment = new EnvVars("GIT_COMMIT", PROJECT_COMMIT);
        Run<?, ?> run = createRun(environment, buildData);
        when(gitSCM.getBuildData(run)).thenReturn(buildData);
        var workspace = createWorkTree();
        GitClient gitClient = mock(GitClient.class);
        when(gitSCM.createClient(NULL_LISTENER, environment, run, workspace)).thenReturn(gitClient);
        when(gitClient.revParse(PROJECT_COMMIT)).thenReturn(null);
        when(gitClient.revParse("HEAD")).thenReturn(mock(ObjectId.class));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, run, workspace, NULL_LISTENER, logger);

        assertThat(validator.isGitRepository()).isFalse();
        assertThat(logger.getInfoMessages())
                .anySatisfy(message -> assertThat(message).contains(PROJECT_COMMIT));
    }

    @Test
    void isGitRepositoryShouldReturnTrueForShallowClone() throws IOException, InterruptedException {
        GitSCM gitSCM = createShallowGitScm();
        Run<?, ?> run = mock(Run.class);
        var envVars = new EnvVars();
        when(run.getEnvironment(NULL_LISTENER)).thenReturn(envVars);
        var workspace = createWorkTree();
        GitClient gitClient = mock(GitClient.class);
        when(gitSCM.createClient(NULL_LISTENER, envVars, run, workspace)).thenReturn(gitClient);
        when(gitClient.revParse(anyString())).thenReturn(mock(ObjectId.class));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, run, workspace, NULL_LISTENER, logger);

        assertThat(validator.isGitRepository()).isTrue();
        assertThat(logger.getInfoMessages()).contains(GitRepositoryValidator.INFO_SHALLOW_CLONE_COMMIT_RECORDING);
        assertThat(logger.getInfoMessages()).doesNotContain(GitRepositoryValidator.INFO_SHALLOW_CLONE);
    }

    @Test
    void isFullGitRepositoryShouldReturnFalseForNonGitScm() {
        var logger = createLogger();
        var validator = new GitRepositoryValidator(new NullSCM(), null, createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isFullGitRepository()).isFalse();
        assertThat(logger.getInfoMessages()).contains("SCM 'hudson.scm.NullSCM' is not of type GitSCM");
    }

    @Test
    void isFullGitRepositoryShouldReturnTrueForNonShallowGit() throws IOException, InterruptedException {
        GitSCM gitSCM = createNonShallowGitScm();
        Run<?, ?> run = mock(Run.class);
        var envVars = new EnvVars();
        when(run.getEnvironment(NULL_LISTENER)).thenReturn(envVars);
        var workspace = createWorkTree();
        GitClient gitClient = mock(GitClient.class);
        when(gitSCM.createClient(NULL_LISTENER, envVars, run, workspace)).thenReturn(gitClient);
        when(gitClient.revParse(anyString())).thenReturn(mock(ObjectId.class));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, run, workspace, NULL_LISTENER, logger);

        assertThat(validator.isFullGitRepository()).isTrue();
        assertThat(logger.getInfoMessages()).doesNotContain(GitRepositoryValidator.INFO_SHALLOW_CLONE);
    }

    @Test
    void isFullGitRepositoryShouldReturnFalseForShallowClone() {
        CloneOption shallowOption = mock(CloneOption.class);
        when(shallowOption.isShallow()).thenReturn(true);

        GitSCM gitSCM = mock(GitSCM.class);
        when(gitSCM.getExtensions()).thenReturn(new DescribableList<>(Saveable.NOOP, Lists.list(shallowOption)));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, mock(Run.class), createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isFullGitRepository()).isFalse();
        assertThat(logger.getInfoMessages()).contains(GitRepositoryValidator.INFO_SHALLOW_CLONE);
        assertThat(logger.getInfoMessages()).doesNotContain(GitRepositoryValidator.INFO_SHALLOW_CLONE_COMMIT_RECORDING);
    }

    @Test
    void isShallowCloneShouldReturnFalseForNonGitScm() {
        var validator =
                new GitRepositoryValidator(new NullSCM(), null, createWorkTree(), NULL_LISTENER, createLogger());

        assertThat(validator.isShallowClone()).isFalse();
    }

    @Test
    void isShallowCloneShouldReturnFalseForNonShallowGit() {
        var validator = new GitRepositoryValidator(
                createNonShallowGitScm(), null, createWorkTree(), NULL_LISTENER, createLogger());

        assertThat(validator.isShallowClone()).isFalse();
    }

    @Test
    void isShallowCloneShouldReturnTrueForShallowGit() {
        var validator = new GitRepositoryValidator(
                createShallowGitScm(), null, createWorkTree(), NULL_LISTENER, createLogger());

        assertThat(validator.isShallowClone()).isTrue();
    }

    @Test
    @Issue("https://github.com/jenkinsci/git-forensics-plugin/issues/1307")
    void shouldUseCommitOfScmRatherThanCommitOfEnvironment() throws IOException, InterruptedException {
        var buildData = createBuildData(PROJECT_COMMIT);
        var run = createRun(new EnvVars("GIT_COMMIT", LIBRARY_COMMIT), buildData);

        assertThat(createValidator(createGitScm(run, buildData), run).getHead()).isEqualTo(PROJECT_COMMIT);
    }

    @Test
    void shouldIgnoreCommitOfPreviousBuild() throws IOException, InterruptedException {
        var previousBuildData = createBuildData(PROJECT_COMMIT);
        var run = createRun(new EnvVars("GIT_COMMIT", LIBRARY_COMMIT));

        assertThat(createValidator(createGitScm(run, previousBuildData), run).getHead())
                .isEqualTo(LIBRARY_COMMIT);
    }

    @Test
    void shouldUseCommitOfEnvironmentIfRevisionIsMissing() throws IOException, InterruptedException {
        var buildData = new BuildData();
        var run = createRun(new EnvVars("GIT_COMMIT", LIBRARY_COMMIT), buildData);

        assertThat(createValidator(createGitScm(run, buildData), run).getHead()).isEqualTo(LIBRARY_COMMIT);
    }

    @Test
    void shouldUseHeadIfCommitIsUnknown() throws IOException, InterruptedException {
        var run = createRun(new EnvVars());

        assertThat(createValidator(createNonShallowGitScm(), run).getHead()).isEqualTo("HEAD");
        assertThat(createValidator(new NullSCM(), run).getHead()).isEqualTo("HEAD");
    }

    private GitRepositoryValidator createValidator(final SCM scm, final Run<?, ?> run) {
        return new GitRepositoryValidator(scm, run, createWorkTree(), NULL_LISTENER, createLogger());
    }

    private Run<?, ?> createRun(final EnvVars environment, final BuildData... buildData)
            throws IOException, InterruptedException {
        Run<?, ?> run = mock(Run.class);
        when(run.getEnvironment(NULL_LISTENER)).thenReturn(environment);
        when(run.getActions(BuildData.class)).thenReturn(List.of(buildData));
        return run;
    }

    private GitSCM createGitScm(final Run<?, ?> run, final BuildData buildData) {
        var git = createNonShallowGitScm();
        when(git.getBuildData(run)).thenReturn(buildData);
        return git;
    }

    private BuildData createBuildData(final String commit) {
        var revision = new Revision(ObjectId.fromString(commit));
        var buildData = new BuildData();
        buildData.saveBuild(new Build(revision, 1, Result.SUCCESS));
        return buildData;
    }

    private GitSCM createNonShallowGitScm() {
        GitSCM git = mock(GitSCM.class);
        when(git.getExtensions()).thenReturn(new DescribableList<>(Saveable.NOOP));
        return git;
    }

    private GitSCM createShallowGitScm() {
        CloneOption shallowOption = mock(CloneOption.class);
        when(shallowOption.isShallow()).thenReturn(true);

        GitSCM git = mock(GitSCM.class);
        when(git.getExtensions()).thenReturn(new DescribableList<>(Saveable.NOOP, Lists.list(shallowOption)));
        return git;
    }

    private GitSCM createShallowGitScmWithDepth(final int depth) {
        CloneOption shallowOption = mock(CloneOption.class);
        when(shallowOption.isShallow()).thenReturn(true);
        when(shallowOption.getDepth()).thenReturn(depth);

        GitSCM git = mock(GitSCM.class);
        when(git.getExtensions()).thenReturn(new DescribableList<>(Saveable.NOOP, Lists.list(shallowOption)));
        return git;
    }

    @Test
    void isGitRepositoryForBlameShouldReturnFalseForNonGitScm() {
        var logger = createLogger();
        var validator =
                new GitRepositoryValidator(new NullSCM(), mock(Run.class), createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isGitRepositoryForBlame()).isFalse();
        assertThat(logger.getInfoMessages()).contains("SCM 'hudson.scm.NullSCM' is not of type GitSCM");
    }

    @Test
    void isGitRepositoryForBlameShouldSkipShallowCloneWithoutDepth() {
        GitSCM gitSCM = createShallowGitScm();
        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, mock(Run.class), createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isGitRepositoryForBlame()).isFalse();
        assertThat(validator.isShallowClone()).isTrue();
        assertThat(logger.getInfoMessages()).contains(GitRepositoryValidator.INFO_SHALLOW_CLONE);
    }

    @Test
    void isGitRepositoryForBlameShouldSkipShallowCloneWithDepthOne() {
        GitSCM gitSCM = createShallowGitScmWithDepth(1);
        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, mock(Run.class), createWorkTree(), NULL_LISTENER, logger);

        assertThat(validator.isGitRepositoryForBlame()).isFalse();
        assertThat(validator.isShallowClone()).isTrue();
        assertThat(logger.getInfoMessages()).contains(GitRepositoryValidator.INFO_SHALLOW_CLONE);
    }

    @Test
    void isGitRepositoryForBlameShouldAcceptShallowCloneWithDepthGreaterThanOne()
            throws IOException, InterruptedException {
        GitSCM gitSCM = createShallowGitScmWithDepth(50);
        Run<?, ?> run = mock(Run.class);
        var envVars = new EnvVars();
        when(run.getEnvironment(NULL_LISTENER)).thenReturn(envVars);
        var workspace = createWorkTree();
        GitClient gitClient = mock(GitClient.class);
        when(gitSCM.createClient(NULL_LISTENER, envVars, run, workspace)).thenReturn(gitClient);
        when(gitClient.revParse(anyString())).thenReturn(mock(ObjectId.class));

        var logger = createLogger();
        var validator = new GitRepositoryValidator(gitSCM, run, workspace, NULL_LISTENER, logger);

        assertThat(validator.isGitRepositoryForBlame()).isTrue();
        assertThat(validator.isShallowClone()).isTrue();
        assertThat(validator.isFullGitRepository()).isFalse();
        assertThat(logger.getInfoMessages())
                .contains(GitRepositoryValidator.INFO_SHALLOW_CLONE_BLAME.formatted(50))
                .contains(GitRepositoryValidator.INFO_SHALLOW_CLONE);
    }

    private FilePath createWorkTree() {
        File mock = mock(File.class);
        when(mock.getPath()).thenReturn("/");
        return new FilePath(mock);
    }

    private FilteredLog createLogger() {
        return new FilteredLog("errors");
    }
}
