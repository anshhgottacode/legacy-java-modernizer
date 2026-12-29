package com.modernizer.git;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.PathFilter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Manages isolated Git workspaces for repository modernization using Eclipse JGit:
 * cloning (or snapshotting non-Git local directories), creating the modernization branch,
 * and committing per-phase changes including additions, modifications, and deletions.
 */
public class GitWorkspaceService {

    public static final String DEFAULT_BRANCH = "ai-modernize/java21-sb3";

    private static final String BASELINE_BRANCH = "main";
    private static final String BASELINE_COMMIT_MESSAGE = "chore: baseline snapshot";
    private static final String AUTHOR_NAME = "Legacy Java Modernizer";
    private static final String AUTHOR_EMAIL = "modernizer@local";
    private static final Set<String> SKIPPED_COPY_DIRS = Set.of(".git", "target");

    /**
     * Prepares an isolated temporary workspace from a local directory on {@link #DEFAULT_BRANCH}.
     */
    public Path prepareWorkspace(Path sourceRepo) {
        return prepareWorkspace(sourceRepo, createTempWorkspaceDir(), DEFAULT_BRANCH);
    }

    /**
     * Prepares an isolated workspace at {@code targetDir} from a local directory on {@code branchName}.
     * If {@code sourceRepo} contains a {@code .git} directory it is cloned; otherwise its files are
     * copied into {@code targetDir} and initialized with a baseline commit so branching and diffs work
     * identically on standalone benchmark directories.
     */
    public Path prepareWorkspace(Path sourceRepo, Path targetDir, String branchName) {
        Objects.requireNonNull(sourceRepo, "sourceRepo must not be null");
        Path normalizedSource = sourceRepo.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedSource)) {
            throw new IllegalArgumentException("Source repository path is not a directory: " + normalizedSource);
        }
        String validatedBranch = requireNonBlank(branchName, "branchName");
        Path normalizedTarget = prepareEmptyTargetDir(targetDir);

        if (Files.isDirectory(normalizedSource.resolve(".git"))) {
            Path cloned = cloneIntoTarget(normalizedSource.toUri().toString(), normalizedTarget, validatedBranch);
            excludeBuildArtifacts(cloned);
            return cloned;
        }

        copyDirectory(normalizedSource, normalizedTarget);
        try (Git git = Git.init()
                .setDirectory(normalizedTarget.toFile())
                .setInitialBranch(BASELINE_BRANCH)
                .call()) {
            excludeBuildArtifacts(normalizedTarget);
            stageAllAndCommit(git, BASELINE_COMMIT_MESSAGE);
            checkoutOrCreateBranch(git, validatedBranch);
            return normalizedTarget;
        } catch (GitAPIException | IOException e) {
            throw new GitWorkspaceException("Failed to initialize snapshot workspace at " + normalizedTarget, e);
        }
    }

    /**
     * Clones a Git repository URI into a new temporary directory and checks out {@link #DEFAULT_BRANCH}.
     */
    public Path cloneToTempWorkspace(String sourceUri) {
        return cloneToWorkspace(sourceUri, createTempWorkspaceDir(), DEFAULT_BRANCH);
    }

    /**
     * Clones a Git repository URI into {@code targetDir} and checks out {@code branchName}.
     */
    public Path cloneToWorkspace(String sourceUri, Path targetDir, String branchName) {
        String validatedUri = requireNonBlank(sourceUri, "sourceUri");
        String validatedBranch = requireNonBlank(branchName, "branchName");
        Path normalizedTarget = prepareEmptyTargetDir(targetDir);
        return cloneIntoTarget(validatedUri, normalizedTarget, validatedBranch);
    }

    /**
     * Stages all added, modified, and deleted files in {@code workspaceDir} and creates a phase commit.
     *
     * @return the new commit SHA, or {@link Optional#empty()} if the working tree has no changes
     */
    public Optional<String> commitPhase(Path workspaceDir, String commitMessage) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        String validatedMessage = requireNonBlank(commitMessage, "commitMessage");

        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            if (git.status().call().isClean()) {
                return Optional.empty();
            }
            RevCommit commit = stageAllAndCommit(git, validatedMessage);
            return Optional.of(commit.getId().getName());
        } catch (GitAPIException | IOException e) {
            throw new GitWorkspaceException("Failed to commit phase in workspace " + normalizedWorkspace, e);
        }
    }

    /**
     * Returns the current checked-out branch name in {@code workspaceDir}.
     */
    public String currentBranch(Path workspaceDir) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            return git.getRepository().getBranch();
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to read current branch in workspace " + normalizedWorkspace, e);
        }
    }

    /**
     * Pushes {@code branchName} to {@code origin} without credentials (for local/bare remotes).
     */
    public void pushBranch(Path workspaceDir, String branchName) {
        pushBranch(workspaceDir, branchName, null);
    }

    /**
     * Pushes {@code branchName} to {@code origin}, authenticating over HTTPS with {@code authToken}
     * via {@code x-access-token} when provided. Throws {@link GitWorkspaceException} if any ref update fails.
     */
    public void pushBranch(Path workspaceDir, String branchName, String authToken) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        String validatedBranch = requireNonBlank(branchName, "branchName");
        RefSpec refSpec = new RefSpec("refs/heads/" + validatedBranch + ":refs/heads/" + validatedBranch);

        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            var pushCommand = git.push()
                    .setRemote("origin")
                    .setRefSpecs(refSpec);
            if (authToken != null && !authToken.isBlank()) {
                pushCommand.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token", authToken));
            }
            Iterable<PushResult> results = pushCommand.call();
            for (PushResult result : results) {
                for (RemoteRefUpdate update : result.getRemoteUpdates()) {
                    RemoteRefUpdate.Status status = update.getStatus();
                    if (status != RemoteRefUpdate.Status.OK
                            && status != RemoteRefUpdate.Status.UP_TO_DATE) {
                        throw new GitWorkspaceException(
                                "Failed to push branch " + validatedBranch + " to origin ("
                                        + formatPushFailureReason(status, update.getMessage()) + ")"
                        );
                    }
                }
            }
        } catch (GitAPIException | IOException e) {
            throw new GitWorkspaceException("Failed to push branch " + validatedBranch + " from " + normalizedWorkspace, e);
        }
    }

    static String formatPushFailureReason(RemoteRefUpdate.Status status, String message) {
        String base = message == null ? status.name() : status.name() + ": " + message;
        if (message != null && message.toLowerCase(java.util.Locale.ROOT).contains("workflow")) {
            return base
                    + " — OpenRewrite updated .github/workflows/*; grant 'workflow' scope on your classic PAT "
                    + "(or 'Workflows: Read and write' on a fine-grained PAT) and retry.";
        }
        return base;
    }

    /**
     * Returns the configured URL for {@code remoteName} (e.g., {@code origin}), if present.
     */
    public Optional<String> remoteUrl(Path workspaceDir, String remoteName) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        String validatedRemote = requireNonBlank(remoteName, "remoteName");
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            return Optional.ofNullable(git.getRepository().getConfig().getString("remote", validatedRemote, "url"));
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to read remote URL for " + validatedRemote + " in " + normalizedWorkspace, e);
        }
    }

    /**
     * Resolves the base branch name (e.g., {@code main} or {@code master}) for pull requests.
     */
    public String baselineBranch(Path workspaceDir) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            Repository repo = git.getRepository();
            Ref originHead = repo.exactRef("refs/remotes/origin/HEAD");
            if (originHead != null && originHead.isSymbolic()) {
                String target = originHead.getTarget().getName();
                String prefix = "refs/remotes/origin/";
                if (target.startsWith(prefix)) {
                    return target.substring(prefix.length());
                }
            }
            if (repo.exactRef("refs/heads/main") != null) {
                return "main";
            }
            if (repo.exactRef("refs/heads/master") != null) {
                return "master";
            }
            return BASELINE_BRANCH;
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to resolve baseline branch in " + normalizedWorkspace, e);
        }
    }

    /**
     * Returns the full SHA-1 object name of {@code HEAD} in {@code workspaceDir}.
     */
    public String headCommitSha(Path workspaceDir) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            return resolveObjectId(git.getRepository(), "HEAD").getName();
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to resolve HEAD in workspace " + normalizedWorkspace, e);
        }
    }

    /**
     * Hard-resets {@code HEAD}, index, and working tree to {@code revision} (commit SHA, branch, or ref)
     * and removes untracked files/directories created after that commit.
     *
     * @return the resolved full SHA-1 of the commit rolled back to
     */
    public String resetToCommit(Path workspaceDir, String revision) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        String validatedRevision = requireNonBlank(revision, "revision");

        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            ObjectId targetId = resolveObjectId(git.getRepository(), validatedRevision);
            git.reset()
                    .setMode(ResetCommand.ResetType.HARD)
                    .setRef(targetId.getName())
                    .call();
            git.clean()
                    .setCleanDirectories(true)
                    .setForce(true)
                    .call();
            return targetId.getName();
        } catch (GitAPIException | IOException e) {
            throw new GitWorkspaceException(
                    "Failed to reset workspace " + normalizedWorkspace + " to " + validatedRevision, e);
        }
    }

    /**
     * Generates a unified diff of uncommitted working-tree changes against {@code HEAD}.
     */
    public String diffWorkingTree(Path workspaceDir) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            Repository repo = git.getRepository();
            ObjectId headId = resolveObjectId(repo, "HEAD");
            AbstractTreeIterator headTree = prepareCommitTreeParser(repo, headId);
            return formatDiff(repo, headTree, new FileTreeIterator(repo));
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to compute working-tree diff in " + normalizedWorkspace, e);
        }
    }

    /**
     * Generates a unified diff between {@code oldRevision} and {@code newRevision}
     * (branch names, tags, or commit SHAs).
     */
    public String diffBetweenCommits(Path workspaceDir, String oldRevision, String newRevision) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        String oldRev = requireNonBlank(oldRevision, "oldRevision");
        String newRev = requireNonBlank(newRevision, "newRevision");

        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            Repository repo = git.getRepository();
            ObjectId oldId = resolveObjectId(repo, oldRev);
            ObjectId newId = resolveObjectId(repo, newRev);
            if (oldId.equals(newId)) {
                return "";
            }
            return formatDiff(
                    repo,
                    prepareCommitTreeParser(repo, oldId),
                    prepareCommitTreeParser(repo, newId)
            );
        } catch (IOException e) {
            throw new GitWorkspaceException(
                    "Failed to diff " + oldRev + ".." + newRev + " in " + normalizedWorkspace, e);
        }
    }

    /**
     * Generates a unified diff from the workspace's baseline branch/commit to {@code HEAD}.
     */
    public String diffFromBaseline(Path workspaceDir) {
        return diffFromBaseline(workspaceDir, null);
    }

    /**
     * Generates a unified diff from the workspace's baseline branch/commit to {@code HEAD},
     * optionally restricted to a single repository-relative path.
     */
    public String diffFromBaseline(Path workspaceDir, String relativePath) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            Repository repo = git.getRepository();
            ObjectId baseId = resolveBaselineId(repo);
            ObjectId headId = resolveObjectId(repo, "HEAD");
            if (baseId.equals(headId)) {
                return "";
            }
            return formatDiff(
                    repo,
                    prepareCommitTreeParser(repo, baseId),
                    prepareCommitTreeParser(repo, headId),
                    relativePath
            );
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to compute baseline diff in " + normalizedWorkspace, e);
        }
    }

    /**
     * Returns repository-relative paths added, modified, or deleted between baseline and {@code HEAD}.
     */
    public List<String> changedFilesFromBaseline(Path workspaceDir) {
        Path normalizedWorkspace = requireWorkspaceDir(workspaceDir);
        try (Git git = Git.open(normalizedWorkspace.toFile())) {
            Repository repo = git.getRepository();
            ObjectId baseId = resolveBaselineId(repo);
            ObjectId headId = resolveObjectId(repo, "HEAD");
            if (baseId.equals(headId)) {
                return List.of();
            }
            try (DiffFormatter formatter = new DiffFormatter(OutputStream.nullOutputStream())) {
                formatter.setRepository(repo);
                formatter.setDetectRenames(true);
                List<DiffEntry> entries = formatter.scan(
                        prepareCommitTreeParser(repo, baseId),
                        prepareCommitTreeParser(repo, headId)
                );
                return entries.stream()
                        .map(entry -> entry.getChangeType() == DiffEntry.ChangeType.DELETE
                                ? entry.getOldPath()
                                : entry.getNewPath())
                        .toList();
            }
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to list changed files in " + normalizedWorkspace, e);
        }
    }

    private static String formatDiff(
            Repository repo,
            AbstractTreeIterator oldTree,
            AbstractTreeIterator newTree
    ) throws IOException {
        return formatDiff(repo, oldTree, newTree, null);
    }

    private static String formatDiff(
            Repository repo,
            AbstractTreeIterator oldTree,
            AbstractTreeIterator newTree,
            String relativePath
    ) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DiffFormatter formatter = new DiffFormatter(out)) {
            formatter.setRepository(repo);
            formatter.setDiffComparator(RawTextComparator.DEFAULT);
            formatter.setDetectRenames(true);
            formatter.setContext(3);
            if (relativePath != null && !relativePath.isBlank()) {
                formatter.setPathFilter(PathFilter.create(relativePath.replace('\\', '/')));
            }
            formatter.format(oldTree, newTree);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static CanonicalTreeParser prepareCommitTreeParser(Repository repo, ObjectId commitId) throws IOException {
        try (RevWalk revWalk = new RevWalk(repo);
             ObjectReader reader = repo.newObjectReader()) {
            RevCommit commit = revWalk.parseCommit(commitId);
            CanonicalTreeParser treeParser = new CanonicalTreeParser();
            treeParser.reset(reader, commit.getTree().getId());
            return treeParser;
        }
    }

    private static ObjectId resolveObjectId(Repository repo, String revision) throws IOException {
        ObjectId id = repo.resolve(revision);
        if (id == null) {
            throw new IllegalArgumentException("Cannot resolve Git revision: " + revision);
        }
        return id;
    }

    private static ObjectId resolveBaselineId(Repository repo) throws IOException {
        for (String candidate : List.of("refs/remotes/origin/HEAD", "refs/heads/main", "refs/heads/master")) {
            ObjectId resolved = repo.resolve(candidate);
            if (resolved != null) {
                return resolved;
            }
        }
        throw new IllegalStateException("Cannot determine baseline commit for workspace");
    }

    private static Path cloneIntoTarget(String sourceUri, Path normalizedTarget, String branchName) {
        try (Git git = Git.cloneRepository()
                .setURI(sourceUri)
                .setDirectory(normalizedTarget.toFile())
                .call()) {
            if (git.getRepository().resolve("HEAD") == null) {
                throw new IllegalStateException("Source repository has no commits on HEAD: " + sourceUri);
            }
            checkoutOrCreateBranch(git, branchName);
            return normalizedTarget;
        } catch (GitAPIException | IOException e) {
            throw new GitWorkspaceException("Failed to clone repository " + sourceUri + " into " + normalizedTarget, e);
        }
    }

    private static void checkoutOrCreateBranch(Git git, String branchName) throws GitAPIException, IOException {
        boolean branchExists = git.getRepository().findRef(branchName) != null;
        git.checkout()
                .setCreateBranch(!branchExists)
                .setName(branchName)
                .call();
    }

    /**
     * Ensures Maven build outputs are ignored locally via {@code .git/info/exclude}
     * without modifying the repository's tracked {@code .gitignore}.
     */
    private static void excludeBuildArtifacts(Path workspaceDir) {
        Path excludeFile = workspaceDir.resolve(".git/info/exclude");
        try {
            Files.createDirectories(excludeFile.getParent());
            String existing = Files.isRegularFile(excludeFile)
                    ? Files.readString(excludeFile, StandardCharsets.UTF_8)
                    : "";
            if (!existing.lines().map(String::trim).anyMatch(line -> line.equals("target/") || line.equals("/target/"))) {
                String prefix = existing.isEmpty() || existing.endsWith("\n") ? "" : "\n";
                Files.writeString(excludeFile, existing + prefix + "target/\n", StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to update .git/info/exclude in " + workspaceDir, e);
        }
    }

    private static RevCommit stageAllAndCommit(Git git, String message) throws GitAPIException {
        // JGit requires both calls: addFilepattern(".") stages new/modified files,
        // while setUpdate(true) stages tracked file deletions.
        git.add().addFilepattern(".").call();
        git.add().setUpdate(true).addFilepattern(".").call();
        PersonIdent identity = new PersonIdent(AUTHOR_NAME, AUTHOR_EMAIL);
        return git.commit()
                .setMessage(message)
                .setAuthor(identity)
                .setCommitter(identity)
                .call();
    }

    private static Path createTempWorkspaceDir() {
        try {
            return Files.createTempDirectory("modernizer-ws-");
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to create temporary workspace directory", e);
        }
    }

    private static Path prepareEmptyTargetDir(Path targetDir) {
        Objects.requireNonNull(targetDir, "targetDir must not be null");
        Path normalized = targetDir.toAbsolutePath().normalize();
        try {
            if (Files.exists(normalized)) {
                if (!Files.isDirectory(normalized)) {
                    throw new IllegalArgumentException("Target path exists and is not a directory: " + normalized);
                }
                try (var entries = Files.list(normalized)) {
                    if (entries.findAny().isPresent()) {
                        throw new IllegalArgumentException("Target workspace directory must be empty: " + normalized);
                    }
                }
            } else {
                Files.createDirectories(normalized);
            }
            return normalized;
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to prepare workspace directory " + normalized, e);
        }
    }

    private static Path requireWorkspaceDir(Path workspaceDir) {
        Objects.requireNonNull(workspaceDir, "workspaceDir must not be null");
        Path normalized = workspaceDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized.resolve(".git"))) {
            throw new IllegalArgumentException("Not a Git workspace directory: " + normalized);
        }
        return normalized;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }

    private static void copyDirectory(Path source, Path target) {
        try {
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    if (!dir.equals(source) && SKIPPED_COPY_DIRS.contains(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    Path destination = target.resolve(source.relativize(dir));
                    Files.createDirectories(destination);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Path destination = target.resolve(source.relativize(file));
                    Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new GitWorkspaceException("Failed to copy source directory " + source + " to " + target, e);
        }
    }
}
