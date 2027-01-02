package io.jenkins.plugins.forensics.git.delta;

import edu.hm.hafner.util.FilteredLog;
import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.forensics.delta.Change;
import io.jenkins.plugins.forensics.delta.ChangeEditType;
import io.jenkins.plugins.forensics.delta.Delta;
import io.jenkins.plugins.forensics.delta.FileChanges;
import io.jenkins.plugins.forensics.delta.FileEditType;
import io.jenkins.plugins.forensics.git.util.AbstractRepositoryCallback;
import io.jenkins.plugins.forensics.git.util.RemoteResultWrapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.errors.LargeObjectException;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;

/**
 * Repository callback that calculates the code difference - so called 'delta' - between two commits.
 *
 * @author Florian Orendi
 */
public class DeltaRepositoryCallback extends AbstractRepositoryCallback<RemoteResultWrapper<Delta>> {
    @Serial
    private static final long serialVersionUID = -4561284338216569043L;

    private final String currentCommitId;
    private final String referenceCommitId;

    /**
     * Creates an instance which can be used for executing a Git repository callback.
     *
     * @param currentCommitId
     *         The commit ID of the currently processed commit
     * @param referenceCommitId
     *         The commit ID of the reference commit.
     */
    public DeltaRepositoryCallback(final String currentCommitId, final String referenceCommitId) {
        super();

        this.currentCommitId = currentCommitId;
        this.referenceCommitId = referenceCommitId;
    }

    @Override
    public RemoteResultWrapper<Delta> invoke(final Repository repository, final VirtualChannel channel)
            throws IOException {
        return calculateDelta(repository);
    }

    /**
     * Calculates the delta between the commits {@link #currentCommitId} and {@link #referenceCommitId} by using the Git
     * repository.
     *
     * @param repository
     *         The Git repository.
     *
     * @return a serializable wrapper containing the delta
     * @throws IOException
     *         if communicating with Git failed
     */
    private RemoteResultWrapper<Delta> calculateDelta(final Repository repository) throws IOException {
        var title = "Errors while computing Git delta in %s:".formatted(repository.getIdentifier());
        try (var walk = new RevWalk(repository)) {
            var currentCommit = walk.parseCommit(ObjectId.fromString(currentCommitId));
            var referenceCommit = walk.parseCommit(ObjectId.fromString(referenceCommitId));

            var diffStream = new ByteArrayOutputStream();

            FilteredLog log = new FilteredLog(title);
            log.logInfo("-> Start scanning for differences between commits...");

            try (var diffFormatter = new DiffFormatter(diffStream)) {
                diffFormatter.setDiffComparator(RawTextComparator.WS_IGNORE_ALL);
                diffFormatter.setRepository(repository);
                // enabling rename detection requires a set repository
                diffFormatter.setDetectRenames(true);

                final List<DiffEntry> diffEntries = diffFormatter.scan(referenceCommit, currentCommit);
                final Map<String, FileChanges> fileChangesMap = new HashMap<>();

                log.logInfo("-> %d files contain changes", diffEntries.size());

                for (DiffEntry diffEntry : diffEntries) {
                    if (FileMode.GITLINK.equals(diffEntry.getOldMode())
                            || FileMode.GITLINK.equals(diffEntry.getNewMode())) {
                        // Submodule IDs refer to commits in another repository, not file content in this one.
                        diffFormatter.format(diffEntry);
                    } else {
                        var fileEditType = getFileEditType(diffEntry.getChangeType());
                        var fileChanges = createFileChanges(fileEditType, diffEntry, diffFormatter, repository);

                        var fileId = getFileId(diffEntry, fileEditType);
                        fileChangesMap.put(fileId, fileChanges);
                    }
                }

                log.logInfo("-> Creating the Git diff file");
                var diffFile = diffStream.toString(StandardCharsets.UTF_8);

                var delta = new GitDelta(currentCommitId, referenceCommitId, fileChangesMap, diffFile);
                RemoteResultWrapper<Delta> wrapper = new RemoteResultWrapper<>(delta, title);

                log.logInfo("-> Git code delta successfully calculated");
                wrapper.merge(log);

                return wrapper;
            }
        } catch (MissingObjectException exception) {
            var delta = new GitDelta(currentCommitId, referenceCommitId, Map.of(), exception.getMessage());
            RemoteResultWrapper<Delta> wrapper = new RemoteResultWrapper<>(delta, title);

            wrapper.logException(
                    exception, "Could not find the specified commit - is the SCM parameter correctly set?");

            return wrapper;
        }
    }

    /**
     * Gets the ID of the edited file, which is represented by the passed {@link DiffEntry}. The Git object ID depends on
     * the content only, so it is combined with the path: otherwise, files with the same content would have the same ID.
     * If it is a deleted file, the old values before the edit are used.
     *
     * @param diffEntry
     *         Represents the edits of a file
     * @param fileEditType
     *         The {@link FileEditType}
     *
     * @return the file ID
     */
    private String getFileId(final DiffEntry diffEntry, final FileEditType fileEditType) {
        if (FileEditType.DELETE == fileEditType) {
            return diffEntry.getOldId().name() + ":" + diffEntry.getOldPath();
        } else {
            return diffEntry.getNewId().name() + ":" + diffEntry.getNewPath();
        }
    }

    /**
     * Creates an instance of {@link FileChanges} which wraps the information about all changes made to a specific
     * file.
     *
     * @param fileEditType
     *         The type which shows how the file has been affected
     * @param diffEntry
     *         The wrapper created by Git which contains the made changes to a specific file
     * @param diffFormatter
     *         The Git formatter for a patch script
     * @param repository
     *         The Git repository
     *
     * @return the information about changes made to a specific file
     * @throws IOException
     *         if accessing Git resources failed
     */
    private FileChanges createFileChanges(
            final FileEditType fileEditType,
            final DiffEntry diffEntry,
            final DiffFormatter diffFormatter,
            final Repository repository)
            throws IOException {
        String filePath;
        String oldFilePath;
        String fileContent;
        if (fileEditType == FileEditType.DELETE) {
            fileContent = getFileContent(diffEntry.getOldId().toObjectId(), repository);
            oldFilePath = diffEntry.getOldPath();
            filePath = "";
        } else {
            if (fileEditType == FileEditType.ADD) {
                oldFilePath = "";
            } else {
                oldFilePath = diffEntry.getOldPath();
            }
            fileContent = getFileContent(diffEntry.getNewId().toObjectId(), repository);
            filePath = diffEntry.getNewPath();
        }

        diffFormatter.format(diffEntry);

        var fileChanges =
                new FileChanges(filePath, oldFilePath, fileContent, fileEditType, new EnumMap<>(ChangeEditType.class));

        for (Edit edit : diffFormatter.toFileHeader(diffEntry).toEditList()) {
            createChange(edit).ifPresent(fileChanges::addChange);
        }

        return fileChanges;
    }

    /**
     * Reads the content of a file which is specified by its id - the {@link ObjectId}.
     *
     * @param fileId
     *         The file id
     * @param repository
     *         The Git repository
     *
     * @return the file content
     * @throws IOException
     *         if reading failed
     */
    private String getFileContent(final ObjectId fileId, final Repository repository) throws IOException {
        try (var objectDatabase = repository.getObjectDatabase()) {
            var objectLoader = objectDatabase.open(fileId);
            if (objectLoader.isLarge()) {
                return new String(objectLoader.getCachedBytes(1000), StandardCharsets.UTF_8);
            }

            return new String(objectLoader.getCachedBytes(), StandardCharsets.UTF_8);
        } catch (LargeObjectException exception) {
            return "... skipped large file content ...";
        }
    }

    /**
     * Transforms the Git specific {@link ChangeType} to the general model {@link FileEditType}.
     *
     * @param type
     *         The Git specific change type
     *
     * @return the transformed general type
     */
    private FileEditType getFileEditType(final ChangeType type) {
        return switch (type) {
            case ADD -> FileEditType.ADD;
            case DELETE -> FileEditType.DELETE;
            case MODIFY -> FileEditType.MODIFY;
            case RENAME -> FileEditType.RENAME;
            case COPY -> FileEditType.COPY;
        };
    }

    /**
     * Transforms the Git specific {@link Edit.Type} to the general model {@link ChangeEditType}.
     *
     * @param type
     *         The Git specific edit type
     *
     * @return the transformed general type
     */
    private ChangeEditType getChangeEditType(final Edit.Type type) {
        return switch (type) {
            case INSERT -> ChangeEditType.INSERT;
            case DELETE -> ChangeEditType.DELETE;
            case REPLACE -> ChangeEditType.REPLACE;
            case EMPTY -> ChangeEditType.EMPTY;
        };
    }

    /**
     * Processes an edit on a file and returns a {@link Change} which wraps the information about this edit.
     *
     * @param edit
     *         The edit to be processed
     *
     * @return the created change if there is an edit that is not empty, or an empty optional otherwise
     */
    private Optional<Change> createChange(final Edit edit) {
        var changeEditType = getChangeEditType(edit.getType());
        // add 1 to the 'begin' of the interval which is relevant for determining the made change since the begin is
        // included and the index is zero based ('end' does not need this because the value is excluded anyway)
        if (changeEditType == ChangeEditType.DELETE) {
            return Optional.of(
                    new Change(changeEditType, edit.getBeginA() + 1, edit.getEndA(), edit.getBeginB(), edit.getEndB()));
        } else if (changeEditType == ChangeEditType.INSERT) {
            return Optional.of(
                    new Change(changeEditType, edit.getBeginA(), edit.getEndA(), edit.getBeginB() + 1, edit.getEndB()));
        } else if (changeEditType == ChangeEditType.REPLACE) {
            return Optional.of(new Change(
                    changeEditType, edit.getBeginA() + 1, edit.getEndA(), edit.getBeginB() + 1, edit.getEndB()));
        }
        return Optional.empty();
    }
}
