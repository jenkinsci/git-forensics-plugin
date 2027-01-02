package io.jenkins.plugins.forensics.git.util;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.VisibleForTesting;
import hudson.EnvVars;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.plugins.git.GitException;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.Revision;
import hudson.plugins.git.extensions.impl.CloneOption;
import hudson.plugins.git.util.BuildData;
import hudson.scm.SCM;
import java.io.IOException;
import java.util.Optional;
import org.jenkinsci.plugins.gitclient.GitClient;

/**
 * Inspects a given working tree and determines if this path is a valid Git repository that can be used to run one of
 * the forensics analyzers.
 *
 * <p>The commit that is validated is the commit that the build data of the associated SCM has recorded. If no commit
 * has been recorded for the SCM, then the {@code HEAD} of the inspected working tree is validated instead of the
 * {@code GIT_COMMIT} of the build environment: a build may collect several repositories (pipeline libraries, several
 * checkouts, or the collections of a parallel pipeline that runs on several agents), and the environment then holds
 * the commit of just one of them - a commit that another working tree does not necessarily contain.
 *
 * @author Ullrich Hafner
 */
public class GitRepositoryValidator {
    /** Info message when a shallow clone is detected and blame/mining is skipped. */
    @VisibleForTesting
    public static final String INFO_SHALLOW_CLONE =
            "Skipping issues blame since Git has been configured with shallow clone";

    /** Info message when a shallow clone with depth greater than 1 is detected and blame is limited. */
    @VisibleForTesting
    public static final String INFO_SHALLOW_CLONE_BLAME =
            "Git has been configured with shallow clone (depth %d) - blame will be limited to the available commits";

    /** Info message when a shallow clone is detected but commit recording is still performed. */
    @VisibleForTesting
    public static final String INFO_SHALLOW_CLONE_COMMIT_RECORDING =
            "Git has been configured with shallow clone - commit recording will be limited to the available commits";

    private static final String HEAD = "HEAD";

    private final SCM scm;
    private final Run<?, ?> build;
    private final FilePath workTree;
    private final TaskListener listener;
    private final FilteredLog logger;

    /**
     * Creates a new {@link GitRepositoryValidator}.
     *
     * @param scm
     *         the {@link SCM} to create the blamer for
     * @param build
     *         the current build
     * @param workTree
     *         the working tree to inspect
     * @param listener
     *         a task listener
     * @param logger
     *         a logger to report error messages
     */
    public GitRepositoryValidator(
            final SCM scm,
            final Run<?, ?> build,
            final FilePath workTree,
            final TaskListener listener,
            final FilteredLog logger) {
        this.scm = scm;
        this.build = build;
        this.workTree = workTree;
        this.listener = listener;
        this.logger = logger;
    }

    /**
     * Returns whether the specified working tree contains a valid Git repository. Shallow clones are accepted
     * for operations that do not require full history (e.g., commit recording).
     *
     * @return {@code true} if the working tree contains a valid repository (including shallow clones),
     *         {@code false} otherwise
     */
    public boolean isGitRepository() {
        if (scm instanceof GitSCM) {
            return isValidGitRoot((GitSCM) scm, ShallowClonePolicy.ALLOW);
        }
        logger.logInfo("SCM '%s' is not of type GitSCM", scm.getType());
        return false;
    }

    /**
     * Returns whether the specified working tree contains a valid Git repository with full history (no shallow
     * clone). This is required for operations that need full commit history, such as repository mining and delta
     * calculation.
     *
     * @return {@code true} if the working tree contains a valid non-shallow repository, {@code false} otherwise
     */
    public boolean isFullGitRepository() {
        if (scm instanceof GitSCM) {
            return isValidGitRoot((GitSCM) scm, ShallowClonePolicy.REJECT);
        }
        logger.logInfo("SCM '%s' is not of type GitSCM", scm.getType());
        return false;
    }

    /**
     * Returns whether the specified working tree contains a valid Git repository suitable for blame analysis. Shallow
     * clones with a configured depth greater than 1 are accepted, though blame results will be limited to the available
     * commit history.
     *
     * @return {@code true} if the working tree contains a valid repository for blame analysis, {@code false} otherwise
     */
    public boolean isGitRepositoryForBlame() {
        if (scm instanceof GitSCM) {
            return isValidGitRoot((GitSCM) scm, ShallowClonePolicy.ALLOW_DEPTH_GREATER_THAN_ONE);
        }
        logger.logInfo("SCM '%s' is not of type GitSCM", scm.getType());
        return false;
    }

    /**
     * Returns whether the Git repository is configured as a shallow clone.
     *
     * @return {@code true} if the repository is a shallow clone, {@code false} otherwise
     */
    public boolean isShallowClone() {
        return scm instanceof GitSCM && isShallow((GitSCM) scm);
    }

    private boolean isValidGitRoot(final GitSCM git, final ShallowClonePolicy policy) {
        var shallowOption = findShallowCloneOption(git);
        if (shallowOption.isPresent() && !acceptShallowClone(shallowOption.get(), policy)) {
            return false;
        }

        try {
            var gitClient = createClient();
            var commit = findCheckedOutCommit().orElse(HEAD);
            try {
                if (gitClient.revParse(commit) != null) {
                    return true;
                }
            } catch (GitException exception) {
                // the commit is not available in this working tree
            }
            logger.logInfo("-> No commit '%s' found in work tree '%s'", commit, workTree);
        } catch (GitException exception) {
            logger.logException(
                    exception, "Exception while creating a GitClient instance for work tree '%s'", workTree);
        } catch (InterruptedException exception) {
            logger.logException(exception, "Interrupted while inspecting work tree '%s'", workTree);
        }

        return false;
    }

    private boolean acceptShallowClone(final CloneOption shallowOption, final ShallowClonePolicy policy) {
        if (policy == ShallowClonePolicy.REJECT) {
            logger.logInfo(INFO_SHALLOW_CLONE);
            return false;
        }
        if (policy == ShallowClonePolicy.ALLOW_DEPTH_GREATER_THAN_ONE) {
            var depth = shallowOption.getDepth();
            if (depth == null || depth <= 1) {
                logger.logInfo(INFO_SHALLOW_CLONE);
                return false;
            }
            logger.logInfo(INFO_SHALLOW_CLONE_BLAME, depth);
            return true;
        }
        logger.logInfo(INFO_SHALLOW_CLONE_COMMIT_RECORDING);
        return true;
    }

    private boolean isShallow(final GitSCM git) {
        return findShallowCloneOption(git).isPresent();
    }

    private Optional<CloneOption> findShallowCloneOption(final GitSCM git) {
        var option = git.getExtensions().get(CloneOption.class);

        if (option != null && option.isShallow()) {
            return Optional.of(option);
        }
        return Optional.empty();
    }

    private enum ShallowClonePolicy {
        ALLOW,
        ALLOW_DEPTH_GREATER_THAN_ONE,
        REJECT
    }

    /**
     * Creates a {@link GitClient} using the field values.
     *
     * @return a {@link GitClient}
     */
    public GitClient createClient() {
        var environment = getEnvironment();
        var workingDirectory = new GitWorkingDirectory((GitSCM) scm, build, workTree, listener, logger);
        try {
            return workingDirectory
                    .withoutForeignDirectory(environment)
                    .createClient(listener, environment, build, workTree);
        } catch (IOException | InterruptedException exception) {
            throw new GitException(exception);
        }
    }

    private EnvVars getEnvironment() {
        try {
            return build.getEnvironment(listener);
        } catch (IOException | InterruptedException exception) {
            throw new GitException(exception);
        }
    }

    /**
     * Returns the commit that has been checked out in the current build for the associated SCM. If a build uses several
     * Git repositories (e.g., a shared pipeline library and the actual project), then the environment variable
     * GIT_COMMIT may refer to a different repository. Therefore, this variable is used only as a fallback if there is no
     * checkout recorded for the associated SCM. If this variable is not set as well, then 'HEAD' will be returned.
     *
     * @return the commit ID of the head, or 'HEAD' if the commit ID is unknown
     */
    public String getHead() {
        return findCheckedOutCommit().orElseGet(this::getHeadFromEnvironment);
    }

    private Optional<String> findCheckedOutCommit() {
        if (scm instanceof GitSCM git) {
            // GitSCM also searches in previous builds: such an outdated commit must not be used for the current build
            return Optional.ofNullable(git.getBuildData(build))
                    .filter(build.getActions(BuildData.class)::contains)
                    .map(BuildData::getLastBuiltRevision)
                    .map(Revision::getSha1String);
        }
        return Optional.empty();
    }

    private String getHeadFromEnvironment() {
        try {
            var environment = build.getEnvironment(listener);
            return environment.getOrDefault("GIT_COMMIT", HEAD);
        } catch (IOException | InterruptedException e) {
            // ignore
        }
        return HEAD;
    }

    /**
     * Returns the key for the associated SCM.
     *
     * @return the SCM key
     */
    public String getId() {
        return scm.getKey();
    }

    /**
     * Returns the associated SCM.
     *
     * @return the SCM
     */
    public SCM getScm() {
        return scm;
    }
}
