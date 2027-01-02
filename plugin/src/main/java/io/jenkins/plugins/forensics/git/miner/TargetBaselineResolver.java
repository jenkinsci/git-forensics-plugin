package io.jenkins.plugins.forensics.git.miner;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.Run;
import hudson.plugins.git.GitSCM;
import hudson.plugins.git.Revision;
import hudson.plugins.git.util.BuildData;
import hudson.plugins.git.util.MergeRecord;
import hudson.scm.SCM;
import java.io.IOException;
import java.util.Collection;
import java.util.Optional;
import jenkins.scm.api.SCMHead.HeadByItem;
import jenkins.scm.api.mixin.ChangeRequestSCMHead;
import org.apache.commons.lang3.StringUtils;
import org.jenkinsci.plugins.gitclient.GitClient;

/**
 * Resolves the baseline that is used to compute the diff statistics of a change request: the merge base of
 * {@code HEAD} and the target branch. The target is the target commit that the SCM merged into the build (recorded as
 * {@link MergeRecord}), the target branch of a multibranch change request head, or the baseline that the SCM has
 * recorded in the build data (e.g. the marked revision of the {@code collectGit} step).
 *
 * @author Michael Trimarchi
 */
class TargetBaselineResolver {
    private final GitClient gitClient;
    private final Run<?, ?> build;
    private final SCM scm;
    private final FilteredLog logger;

    TargetBaselineResolver(final GitClient gitClient, final Run<?, ?> build, final SCM scm, final FilteredLog logger) {
        this.gitClient = gitClient;
        this.build = build;
        this.scm = scm;
        this.logger = logger;
    }

    /**
     * Resolves the merge base of {@code HEAD} and the target branch.
     *
     * @return the resolved baseline commit, or an empty optional if no target baseline can be resolved
     *
     * @throws IOException
     *         if the merge base cannot be computed
     * @throws InterruptedException
     *         if the user canceled the processing
     */
    Optional<String> resolve() throws IOException, InterruptedException {
        var targetBranch = resolveTargetBranch();
        var mergedTarget = findMergedTargetCommit();

        if (StringUtils.isNotBlank(targetBranch)) {
            if (StringUtils.isNotBlank(mergedTarget)) {
                return useMergedTargetCommit(mergedTarget);
            }
            var result = gitClient.withRepository(new TargetBranchSelector(targetBranch));
            if (result.hasMergeBase()) {
                logger.logInfo("-> Using merge base '%s' with target branch '%s'", result.getMergeBase(), targetBranch);
                return Optional.of(result.getMergeBase());
            }
            if (result.isBranchFound()) {
                logger.logInfo("-> Target branch '%s' has no common ancestor with HEAD", targetBranch);
            } else {
                logger.logInfo(
                        "-> Target branch '%s' has not been fetched; fetch it to compute the baseline", targetBranch);
            }
        }

        if (StringUtils.isNotBlank(mergedTarget)) {
            return useMergedTargetCommit(mergedTarget);
        }

        var recordedBaseline = resolveBaselineFromBuildData();
        if (StringUtils.isNotBlank(recordedBaseline)) {
            var mergeBase = gitClient.withRepository(new MergeBaseSelector(recordedBaseline));
            if (StringUtils.isNotBlank(mergeBase)) {
                logger.logInfo("-> Using baseline '%s' recorded by the SCM", mergeBase);
                return Optional.of(mergeBase);
            }
            logger.logInfo("-> Baseline '%s' recorded by the SCM has no common ancestor with HEAD", recordedBaseline);
        }

        return Optional.empty();
    }

    private Optional<String> useMergedTargetCommit(final String commit) {
        logger.logInfo("-> Using target commit '%s' merged by the SCM", commit);
        return Optional.of(commit);
    }

    private String findMergedTargetCommit() {
        return build.getActions(MergeRecord.class).stream()
                .map(MergeRecord::getSha1)
                .filter(StringUtils::isNotBlank)
                .findFirst()
                .orElse(StringUtils.EMPTY);
    }

    /**
     * Returns the baseline that the SCM recorded for this build. The marked revision of the collected build data is
     * preferred: it is the commit that the collection used to compute the changelog of the build (e.g. the git-collect
     * step records the merge base of {@code HEAD} and the target branch there), so that exactly the commits are
     * analyzed that the SCM reports as new. If the build does not record such a baseline, then the branch of the built
     * revision that differs from it is used, e.g. the target branch that has been merged into the built revision.
     *
     * @return the baseline that the SCM recorded, or an empty string if the build does not record one
     */
    private String resolveBaselineFromBuildData() {
        for (var buildData : build.getActions(BuildData.class)) {
            if (!matchesScm(buildData)) {
                continue;
            }
            var baseline = findRecordedBaseline(buildData);
            if (StringUtils.isNotBlank(baseline)) {
                return baseline;
            }
        }
        return StringUtils.EMPTY;
    }

    /**
     * Returns the baseline of a single collected build data: the marked revision that the SCM has recorded, or else
     * the branch of the built revision that differs from it.
     *
     * @param buildData
     *         the build data of a collected repository
     *
     * @return the baseline of the build data, or an empty string if it does not record one
     */
    private String findRecordedBaseline(final BuildData buildData) {
        var revision = buildData.getLastBuiltRevision();
        if (revision == null) {
            return StringUtils.EMPTY;
        }
        var markedCommit = getMarkedCommit(buildData);
        if (isDifferentCommit(markedCommit, revision)) {
            logger.logInfo("-> Using the baseline '%s' that the SCM has recorded for this build", markedCommit);
            return markedCommit;
        }
        return findDifferingBranch(revision);
    }

    private String findDifferingBranch(final Revision revision) {
        var branches = revision.getBranches();
        if (branches == null) {
            return StringUtils.EMPTY;
        }
        for (var branch : branches) {
            var head = branch.getSHA1String();
            if (isDifferentCommit(head, revision)) {
                logger.logInfo("-> Detected target branch head '%s' from Git build data", head);
                return head;
            }
        }
        return StringUtils.EMPTY;
    }

    private boolean isDifferentCommit(final String commit, final Revision revision) {
        return StringUtils.isNotBlank(commit) && !commit.equals(revision.getSha1String());
    }

    private String getMarkedCommit(final BuildData buildData) {
        var lastBuild = buildData.lastBuild;
        if (lastBuild == null || lastBuild.marked == null) {
            return StringUtils.EMPTY;
        }
        return lastBuild.marked.getSha1String();
    }

    private boolean matchesScm(final BuildData buildData) {
        var scmName = buildData.getScmName();
        if (StringUtils.isNotBlank(scmName)) {
            return scmName.equals(scm.getKey());
        }
        var remoteUrls = buildData.getRemoteUrls();
        if (remoteUrls == null || remoteUrls.isEmpty()) {
            return true; // no URL information to disambiguate, assume a single SCM
        }
        if (scm instanceof GitSCM gitScm) {
            for (var repository : gitScm.getRepositories()) {
                for (var uri : repository.getURIs()) {
                    if (containsRemoteUrl(remoteUrls, uri.toString())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean containsRemoteUrl(final Collection<String> remoteUrls, final String uri) {
        var normalizedUri = stripGitSuffix(uri);
        return remoteUrls.stream().map(this::stripGitSuffix).anyMatch(normalizedUri::equals);
    }

    private String stripGitSuffix(final String url) {
        return url.replaceAll("/+$", "").replaceAll("[.]git$", "");
    }

    private String resolveTargetBranch() {
        var head = HeadByItem.findHead(build.getParent());
        if (head instanceof ChangeRequestSCMHead changeRequestHead) {
            var target = changeRequestHead.getTarget();
            logger.logInfo("-> Detected a change request for target branch '%s'", target.getName());
            return target.getName();
        }
        logger.logInfo("-> No multibranch change request head detected");
        return StringUtils.EMPTY;
    }
}
