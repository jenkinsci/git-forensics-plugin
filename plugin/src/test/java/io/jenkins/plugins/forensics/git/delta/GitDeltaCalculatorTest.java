package io.jenkins.plugins.forensics.git.delta;

import static io.jenkins.plugins.forensics.git.delta.GitDeltaCalculator.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.FilePath;
import hudson.model.Run;
import io.jenkins.plugins.forensics.delta.Delta;
import io.jenkins.plugins.forensics.git.reference.GitCommitsRecord;
import io.jenkins.plugins.forensics.git.util.RemoteResultWrapper;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.plugins.gitclient.GitClient;
import org.junit.jupiter.api.Test;

/**
 * Tests for the class {@link GitDeltaCalculator}.
 *
 * @author Florian Orendi
 */
class GitDeltaCalculatorTest {
    private static final String EMPTY_SCM_KEY = "";
    private static final String SCM_KEY = "git";
    private static final int STACK_TRACE_SIZE = 50; // exceeds the maximum number of errors of a FilteredLog

    @Test
    void shouldAbortIfCommitsAreEmpty() {
        GitClient gitClient = mock(GitClient.class);
        var deltaCalculator = new GitDeltaCalculator(gitClient, StringUtils.EMPTY);
        var log = new FilteredLog(StringUtils.EMPTY);

        Optional<Delta> result = deltaCalculator.calculateDelta(mock(Run.class), mock(Run.class), EMPTY_SCM_KEY, log);

        assertThat(result).isEmpty();
        assertThat(log.getErrorMessages()).contains(EMPTY_COMMIT_ERROR);
    }

    @Test
    void shouldLogCompleteMessagesOfRemoteCallback() throws IOException, InterruptedException {
        var delta = mock(Delta.class);
        var remoteResult = new RemoteResultWrapper<>(delta, "Errors while computing Git delta:");
        remoteResult.logInfo("Remote info");
        remoteResult.logException(createExceptionWithLongStackTrace(), "Remote error");

        GitClient gitClient = mock(GitClient.class);
        when(gitClient.getWorkTree()).thenReturn(new FilePath(new File("workspace")));
        when(gitClient.withRepository(any())).thenReturn(remoteResult);

        var deltaCalculator = new GitDeltaCalculator(gitClient, SCM_KEY);
        var log = new FilteredLog(StringUtils.EMPTY);

        Optional<Delta> result = deltaCalculator.calculateDelta(createBuild("1"), createBuild("2"), EMPTY_SCM_KEY, log);

        assertThat(result).contains(delta);
        assertThat(log.getInfoMessages()).contains("Remote info");
        assertThat(log.getErrorMessages())
                .hasSizeGreaterThan(STACK_TRACE_SIZE)
                .containsExactlyElementsOf(remoteResult.getErrorMessages());
    }

    private IOException createExceptionWithLongStackTrace() {
        var exception = new IOException("Missing object");
        exception.setStackTrace(IntStream.range(0, STACK_TRACE_SIZE)
                .mapToObj(line -> new StackTraceElement("Class", "method", "Class.java", line))
                .toArray(StackTraceElement[]::new));
        return exception;
    }

    private Run<?, ?> createBuild(final String latestCommit) {
        GitCommitsRecord commits = mock(GitCommitsRecord.class);
        when(commits.getScmKey()).thenReturn(SCM_KEY);
        when(commits.getLatestCommit()).thenReturn(latestCommit);

        Run<?, ?> build = mock(Run.class);
        when(build.getActions(GitCommitsRecord.class)).thenReturn(List.of(commits));
        return build;
    }
}
