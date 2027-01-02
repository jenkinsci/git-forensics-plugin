package io.jenkins.plugins.forensics.git.util;

import edu.hm.hafner.util.FilteredLog;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.GitException;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.extensions.GitSCMExtension;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Resolves the working directory of an SCM configuration against the inspected working tree.
 *
 * <p>The code of a build may be collected by other means than the configured SCM (e.g. by the {@code collectGit}
 * step, or by the fetch commands of a pipeline library), and the directory of such a collection is then relative to
 * the workspace. A directory of a stale configuration may point to the location of another agent, or of another
 * operating system, that does not exist on this agent.</p>
 *
 * @author Michael Trimarchi
 */
class GitWorkingDirectory {
    private final GitSCM gitScm;
    private final Run<?, ?> build;
    private final FilePath workTree;
    private final TaskListener listener;
    private final FilteredLog logger;

    GitWorkingDirectory(
            final GitSCM gitScm,
            final Run<?, ?> build,
            final FilePath workTree,
            final TaskListener listener,
            final FilteredLog logger) {
        this.gitScm = gitScm;
        this.build = build;
        this.workTree = workTree;
        this.listener = listener;
        this.logger = logger;
    }

    /**
     * Returns the SCM without the extensions that resolve the working directory to a location that does not exist
     * on this agent.
     *
     * @param environment
     *         the environment of the build
     *
     * @return the SCM, or a copy of it that does not contain the non-existent directory
     *
     * @throws IOException
     *         if the directory cannot be checked
     * @throws InterruptedException
     *         if the user canceled the processing
     */
    GitSCM withoutForeignDirectory(final EnvVars environment) throws IOException, InterruptedException {
        for (var extension : getExtensions()) {
            var directory = getWorkingDirectory(extension, environment);
            if (directory.isPresent() && !directory.get().exists()) {
                logger.logInfo(
                        "-> Ignoring directory '%s' of SCM '%s': it does not exist on this agent",
                        directory.get().getRemote(), gitScm.getKey());

                return copyWithout(extension);
            }
        }
        return gitScm;
    }

    private Optional<FilePath> getWorkingDirectory(final GitSCMExtension extension, final EnvVars environment) {
        try {
            return Optional.ofNullable(
                    extension.getWorkingDirectory(gitScm, build.getParent(), workTree, environment, listener));
        } catch (IOException | InterruptedException | GitException exception) {
            logger.logException(exception, "Exception while computing the directory of SCM '%s'", gitScm.getKey());
            return Optional.empty();
        }
    }

    private List<GitSCMExtension> getExtensions() {
        return List.copyOf(gitScm.getExtensions());
    }

    private GitSCM copyWithout(final GitSCMExtension toRemove) {
        var extensions = new ArrayList<>(getExtensions());
        extensions.remove(toRemove);

        return new GitSCM(
                gitScm.getUserRemoteConfigs(),
                gitScm.getBranches(),
                gitScm.getBrowser(),
                gitScm.getGitTool(),
                extensions);
    }
}
