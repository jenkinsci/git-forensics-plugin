package io.jenkins.plugins.forensics.git.blame;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.PathUtil;
import hudson.Extension;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.scm.SCM;
import io.jenkins.plugins.forensics.blame.Blamer;
import io.jenkins.plugins.forensics.blame.BlamerFactory;
import io.jenkins.plugins.forensics.git.util.GitRepositoryValidator;
import java.util.Optional;

/**
 * A {@link BlamerFactory} for Git. Handles Git repositories that do not have shallow clone set, or use a shallow
 * clone depth greater than 1.
 *
 * @author Ullrich Hafner
 */
@Extension
public class GitBlamerFactory extends BlamerFactory {
    @Override
    public Optional<Blamer> createBlamer(
            final SCM scm,
            final Run<?, ?> build,
            final FilePath workTree,
            final TaskListener listener,
            final FilteredLog logger) {
        var validator = new GitRepositoryValidator(scm, build, workTree, listener, logger);
        if (validator.isGitRepositoryForBlame()) {
            var client = validator.createClient();
            logger.logInfo(
                    "-> Git blamer successfully created in working tree '%s'",
                    new PathUtil().getAbsolutePath(client.getWorkTree().getRemote()));
            return Optional.of(new GitBlamer(client, validator.getHead()));
        }
        logger.logInfo("-> Git blamer could not be created for SCM '%s' in working tree '%s'", scm, workTree);
        return Optional.empty();
    }
}
