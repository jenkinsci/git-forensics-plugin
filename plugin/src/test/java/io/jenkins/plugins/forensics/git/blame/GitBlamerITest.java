package io.jenkins.plugins.forensics.git.blame;

import static io.jenkins.plugins.forensics.assertions.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Job;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.extensions.impl.CloneOption;
import io.jenkins.plugins.forensics.blame.FileBlame;
import io.jenkins.plugins.forensics.blame.FileLocations;
import io.jenkins.plugins.forensics.git.util.GitITest;
import io.jenkins.plugins.forensics.git.util.GitRepositoryValidator;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link GitBlamer}.
 *
 * @author Ullrich Hafner
 */
class GitBlamerITest extends GitITest {
    /**
     * Verifies that the blames are empty if there are no requests defined.
     */
    @Test
    void shouldCreateEmptyBlamesIfRequestIsEmpty() {
        var gitBlamer = createBlamer();

        var log = createLog();
        var blames = gitBlamer.blame(new FileLocations(), log);

        assertThat(blames).isEmpty();
        assertThat(log.getInfoMessages()).contains("-> Git commit ID = '" + getHead() + "'");
        assertThat(log.getInfoMessages()).contains("-> blamed authors of issues in 0 files");
    }

    /**
     * Verifies that the blames are empty if there are no requests defined.
     */
    @Test
    void shouldCreateBlamesIfRequestIsExistingFile() {
        create2RevisionsWithDifferentAuthors();

        var locations = new FileLocations();
        var absolutePath = ADDITIONAL_FILE;
        locations.addLine(absolutePath, 2);
        locations.addLine(absolutePath, 3);
        locations.addLine(absolutePath, 4);
        locations.addLine(absolutePath, 5);

        var gitBlamer = createBlamer();

        var log = createLog();
        var blames = gitBlamer.blame(locations, log);

        assertThat(blames).hasOnlyFiles(absolutePath);
        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(log.getInfoMessages()).contains("-> blamed authors of issues in 1 files");

        var request = blames.getBlame(absolutePath);
        assertThat(request).hasFileName(absolutePath);

        assertThatBlameIsEmpty(request, 1);
        assertThatBlameIs(request, 2);
        assertThatBlameIsHeadWith(request, 3);
        assertThatBlameIsHeadWith(request, 4);
        assertThatBlameIs(request, 5);
        assertThatBlameIsEmpty(request, 6);
    }

    /**
     * Verifies that the last committer of the whole file is used if no specific line number is given.
     */
    @Test
    @Issue("JENKINS-59252")
    void shouldAssignLastCommitterIfNoLineNumberIsGiven() {
        create2RevisionsWithDifferentAuthors();

        var locations = new FileLocations();
        var absolutePath = ADDITIONAL_FILE;
        locations.addLine(absolutePath, 0);

        var gitBlamer = createBlamer();

        var log = createLog();
        var blames = gitBlamer.blame(locations, log);

        assertThat(blames).hasOnlyFiles(absolutePath);
        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(log.getInfoMessages()).contains("-> blamed authors of issues in 1 files");

        var request = blames.getBlame(absolutePath);
        assertThat(request).hasFileName(absolutePath);

        assertThat(request.getName(0)).isEqualTo(BAR_NAME);
        assertThat(request.getEmail(0)).isEqualTo(BAR_EMAIL);
        assertThat(request.getCommit(0)).isEqualTo(getHead());
    }

    /**
     * Verifies that errors that occur while blaming a file on the agent are reported in the log.
     */
    @Test
    void shouldReportErrorIfFileIsNotInRepository() {
        var locations = new FileLocations();
        locations.addLine("missing.txt", 1);

        var log = createLog();
        var blames = createBlamer().blame(locations, log);

        assertThat(blames).isEmpty();
        assertThat(log.getErrorMessages())
                .contains("Errors while running Git blame:", "- no blame results for file 'missing.txt'");
    }

    /**
     * Verifies that Git blame runs on shallow clones when depth is greater than 1, attributing commits newer than the
     * shallow boundary while leaving lines at or before the shallow boundary empty.
     *
     * @param shallowDirectory
     *         temporary directory for the shallow clone
     *
     * @throws IOException
     *         if accessing the repository fails
     * @throws InterruptedException
     *         if the Git command is interrupted
     */
    @Test
    @Issue("https://github.com/jenkinsci/git-forensics-plugin/issues/1293")
    void shouldBlameShallowCloneWithDepthGreaterThanOne(@TempDir final File shallowDirectory)
            throws IOException, InterruptedException {
        writeFile(ADDITIONAL_FILE, "PRE_BOUNDARY\nBOUNDARY\nMID\nHEAD\n");
        addFile(ADDITIONAL_FILE);
        git("config", "user.name", "PreBoundary");
        git("config", "user.email", "pre@jenkins.io");
        git("commit", "--message=PreBoundary");

        writeFile(ADDITIONAL_FILE, "PRE_BOUNDARY\nBOUNDARY_EDIT\nMID\nHEAD\n");
        addFile(ADDITIONAL_FILE);
        git("config", "user.name", "Boundary");
        git("config", "user.email", "boundary@jenkins.io");
        git("commit", "--message=Boundary");

        writeFile(ADDITIONAL_FILE, "PRE_BOUNDARY\nBOUNDARY_EDIT\nMID_EDIT\nHEAD\n");
        addFile(ADDITIONAL_FILE);
        git("config", "user.name", FOO_NAME);
        git("config", "user.email", FOO_EMAIL);
        git("commit", "--message=Recent");

        writeFile(ADDITIONAL_FILE, "PRE_BOUNDARY\nBOUNDARY_EDIT\nMID_EDIT\nHEAD_EDIT\n");
        addFile(ADDITIONAL_FILE);
        git("config", "user.name", BAR_NAME);
        git("config", "user.email", BAR_EMAIL);
        git("commit", "--message=Head");

        String repositoryUri = "file:///" + getRepositoryRoot();
        git("clone", "--depth=3", repositoryUri, shallowDirectory.getAbsolutePath());

        var shallowOption = new CloneOption(true, false, null, null);
        shallowOption.setDepth(3);
        var scm = new GitSCM(
                GitSCM.createRepoList(repositoryUri, null),
                Collections.emptyList(),
                null,
                null,
                List.of(shallowOption));
        Run<?, ?> run = mock(Run.class);
        Job<?, ?> job = mock(Job.class);
        when(run.getParent()).thenAnswer(i -> job);
        when(run.getEnvironment(TaskListener.NULL)).thenReturn(new EnvVars());

        var log = createLog();
        var blamer =
                new GitBlamerFactory().createBlamer(scm, run, new FilePath(shallowDirectory), TaskListener.NULL, log);

        assertThat(blamer).isPresent();
        assertThat(log.getInfoMessages()).contains(GitRepositoryValidator.INFO_SHALLOW_CLONE_BLAME.formatted(3));

        var locations = new FileLocations();
        locations.addLine(ADDITIONAL_FILE, 1);
        locations.addLine(ADDITIONAL_FILE, 2);
        locations.addLine(ADDITIONAL_FILE, 3);
        locations.addLine(ADDITIONAL_FILE, 4);
        locations.addLine(INITIAL_FILE, 0);

        var blames = blamer.orElseThrow().blame(locations, log);

        assertThat(blames).hasOnlyFiles(ADDITIONAL_FILE, INITIAL_FILE);
        assertThat(log.getErrorMessages()).isEmpty();

        var request = blames.getBlame(ADDITIONAL_FILE);
        assertThatBlameIsEmpty(request, 1);
        assertThat(request.getCommit(1)).isEqualTo("-");
        assertThatBlameIsEmpty(request, 2);
        assertThat(request.getCommit(2)).isEqualTo("-");
        assertThat(request.getName(3)).isEqualTo(FOO_NAME);
        assertThat(request.getEmail(3)).isEqualTo(FOO_EMAIL);
        assertThat(request.getName(4)).isEqualTo(BAR_NAME);
        assertThat(request.getEmail(4)).isEqualTo(BAR_EMAIL);

        var wholeFile = blames.getBlame(INITIAL_FILE);
        assertThat(wholeFile.getName(0)).isEqualTo("-");
        assertThat(wholeFile.getEmail(0)).isEqualTo("-");
        assertThat(wholeFile.getCommit(0)).isEqualTo("-");
    }

    private FilteredLog createLog() {
        return new FilteredLog(StringUtils.EMPTY);
    }

    private GitBlamer createBlamer() {
        return new GitBlamer(createGitClient(), "HEAD");
    }

    private void create2RevisionsWithDifferentAuthors() {
        writeFile(ADDITIONAL_FILE, "OLD\nOLD\nOLD\nOLD\nOLD\nOLD\n");
        git("add", ADDITIONAL_FILE);
        git("config", "user.name", FOO_NAME);
        git("config", "user.email", FOO_EMAIL);
        git("commit", "--message=Init");
        git("rev-parse", "HEAD");

        writeFile(ADDITIONAL_FILE, "OLD\nOLD\nNEW\nNEW\nOLD\nOLD\n");
        git("add", ADDITIONAL_FILE);
        git("config", "user.name", BAR_NAME);
        git("config", "user.email", BAR_EMAIL);
        git("commit", "--message=Change");
        git("rev-parse", "HEAD");
    }

    private void assertThatBlameIsHeadWith(final FileBlame request, final int line) {
        assertThat(request.getName(line)).isEqualTo(BAR_NAME);
        assertThat(request.getEmail(line)).isEqualTo(BAR_EMAIL);
        assertThat(request.getCommit(line)).isEqualTo(getHead());
    }

    private void assertThatBlameIs(final FileBlame request, final int line) {
        assertThat(request.getName(line)).isEqualTo(FOO_NAME);
        assertThat(request.getEmail(line)).isEqualTo(FOO_EMAIL);
        assertThat(request.getCommit(line)).isNotEqualTo(getHead());
    }

    private void assertThatBlameIsEmpty(final FileBlame request, final int line) {
        assertThat(request.getName(line)).isEqualTo("-");
        assertThat(request.getEmail(line)).isEqualTo("-");
        assertThat(request.getCommit(line)).isNotEqualTo(getHead());
    }
}
