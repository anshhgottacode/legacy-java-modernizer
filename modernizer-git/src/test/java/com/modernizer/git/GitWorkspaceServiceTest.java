package com.modernizer.git;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitWorkspaceServiceTest {

    private final GitWorkspaceService service = new GitWorkspaceService();

    @Test
    void clonesGitRepositoryAndChecksOutModernizationBranch(@TempDir Path tempDir) throws Exception {
        Path upstreamRepo = tempDir.resolve("upstream");
        Path workspaceDir = tempDir.resolve("workspace");

        try (Git git = Git.init()
                .setDirectory(upstreamRepo.toFile())
                .setInitialBranch("main")
                .call()) {
            Files.writeString(upstreamRepo.resolve("README.md"), "# legacy app\n");
            git.add().addFilepattern("README.md").call();
            git.commit().setMessage("chore: init").setAuthor("Dev", "dev@example.com").call();
        }

        Path prepared = service.prepareWorkspace(upstreamRepo, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        assertEquals(workspaceDir.toAbsolutePath().normalize(), prepared);
        assertEquals(GitWorkspaceService.DEFAULT_BRANCH, service.currentBranch(prepared));
        assertTrue(Files.exists(prepared.resolve("README.md")));

        // Verify workspace edits remain isolated from the upstream repo
        Files.writeString(prepared.resolve("README.md"), "# modernized app\n");
        assertEquals("# legacy app\n", Files.readString(upstreamRepo.resolve("README.md")));
    }

    @Test
    void snapshotsNonGitDirectoryWithBaselineCommitAndDefaultBranch(@TempDir Path tempDir) throws Exception {
        Path plainDir = tempDir.resolve("plain-app");
        Files.createDirectories(plainDir.resolve("src/main/java"));
        Files.createDirectories(plainDir.resolve("target/classes"));
        Files.writeString(plainDir.resolve("pom.xml"), "<project/>\n");
        Files.writeString(plainDir.resolve("target/classes/ignored.class"), "bytecode");

        Path workspaceDir = tempDir.resolve("snapshot-ws");
        service.prepareWorkspace(plainDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        assertEquals(GitWorkspaceService.DEFAULT_BRANCH, service.currentBranch(workspaceDir));
        assertTrue(Files.exists(workspaceDir.resolve("pom.xml")));
        assertFalse(Files.exists(workspaceDir.resolve("target/classes/ignored.class")));

        try (Git git = Git.open(workspaceDir.toFile())) {
            assertTrue(git.status().call().isClean());
            RevCommit latest = git.log().setMaxCount(1).call().iterator().next();
            assertEquals("chore: baseline snapshot", latest.getFullMessage());
        }
    }

    @Test
    void commitPhaseHandlesNoOpsAdditionsModificationsAndDeletions(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("source");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("KeepAndEdit.java"), "class KeepAndEdit {}\n");
        Files.writeString(sourceDir.resolve("LegacyDeleteMe.java"), "class LegacyDeleteMe {}\n");

        Path workspaceDir = tempDir.resolve("ws");
        service.prepareWorkspace(sourceDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        // Clean working tree produces no commit
        assertEquals(Optional.empty(), service.commitPhase(workspaceDir, "refactor: no-op"));

        // Apply add + modify + delete in the workspace
        Files.writeString(workspaceDir.resolve("KeepAndEdit.java"), "class KeepAndEdit { int v = 21; }\n");
        Files.delete(workspaceDir.resolve("LegacyDeleteMe.java"));
        Files.writeString(workspaceDir.resolve("NewConfig.java"), "class NewConfig {}\n");

        Optional<String> sha = service.commitPhase(workspaceDir, "refactor: apply phase 1");
        assertTrue(sha.isPresent());

        try (Git git = Git.open(workspaceDir.toFile())) {
            assertTrue(git.status().call().isClean());
            RevCommit latest = git.log().setMaxCount(1).call().iterator().next();
            assertEquals(sha.get(), latest.getId().getName());
            assertEquals("refactor: apply phase 1", latest.getFullMessage());
        }
    }

    @Test
    void rejectsNonEmptyTargetWorkspaceAndEmptyUpstreamRepo(@TempDir Path tempDir) throws Exception {
        Path nonEmptyTarget = tempDir.resolve("non-empty");
        Files.createDirectories(nonEmptyTarget);
        Files.writeString(nonEmptyTarget.resolve("existing.txt"), "keep me");

        Path sourceDir = tempDir.resolve("source");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("pom.xml"), "<project/>\n");

        assertThrows(
                IllegalArgumentException.class,
                () -> service.prepareWorkspace(sourceDir, nonEmptyTarget, GitWorkspaceService.DEFAULT_BRANCH)
        );

        Path unbornRepo = tempDir.resolve("unborn-repo");
        try (Git ignored = Git.init().setDirectory(unbornRepo.toFile()).setInitialBranch("main").call()) {
            // initialized with zero commits
        }

        Path emptyTarget = tempDir.resolve("empty-target");
        assertThrows(
                IllegalStateException.class,
                () -> service.prepareWorkspace(unbornRepo, emptyTarget, GitWorkspaceService.DEFAULT_BRANCH)
        );
    }

    @Test
    void formatsWorkingTreeAndMultiPhaseUnifiedDiffsFromBaseline(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("source");
        Files.createDirectories(sourceDir.resolve("src/main/java"));
        Files.writeString(sourceDir.resolve("pom.xml"), "<java.version>1.8</java.version>\n");
        Files.writeString(sourceDir.resolve("src/main/java/Employee.java"),
                "import javax.persistence.Entity;\npublic class Employee {}\n");
        Files.writeString(sourceDir.resolve("src/main/java/OldHelper.java"),
                "public class OldHelper {}\n");

        Path workspaceDir = tempDir.resolve("diff-ws");
        service.prepareWorkspace(sourceDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        assertEquals("", service.diffWorkingTree(workspaceDir));
        assertEquals("", service.diffFromBaseline(workspaceDir));
        assertEquals(List.of(), service.changedFilesFromBaseline(workspaceDir));

        String baseSha = service.headCommitSha(workspaceDir);

        // Phase 1: pom.xml upgrade (check working-tree diff before committing, then commit)
        Files.writeString(workspaceDir.resolve("pom.xml"), "<java.version>21</java.version>\n");
        String unstagedDiff = service.diffWorkingTree(workspaceDir);
        assertTrue(unstagedDiff.contains("--- a/pom.xml"));
        assertTrue(unstagedDiff.contains("+++ b/pom.xml"));
        assertTrue(unstagedDiff.contains("-<java.version>1.8</java.version>"));
        assertTrue(unstagedDiff.contains("+<java.version>21</java.version>"));

        String phase1Sha = service.commitPhase(workspaceDir, "refactor: upgrade pom.xml to Java 21").orElseThrow();
        assertEquals("", service.diffWorkingTree(workspaceDir));

        // Phase 2: modify, add, and delete Java files
        Files.writeString(workspaceDir.resolve("src/main/java/Employee.java"),
                "import jakarta.persistence.Entity;\npublic class Employee {}\n");
        Files.delete(workspaceDir.resolve("src/main/java/OldHelper.java"));
        Files.writeString(workspaceDir.resolve("src/main/java/SecurityConfig.java"),
                "public class SecurityConfig {}\n");

        String phase2Sha = service.commitPhase(workspaceDir, "refactor: migrate javax and security config").orElseThrow();

        String phase2OnlyDiff = service.diffBetweenCommits(workspaceDir, phase1Sha, phase2Sha);
        assertTrue(phase2OnlyDiff.contains("-import javax.persistence.Entity;"));
        assertTrue(phase2OnlyDiff.contains("+import jakarta.persistence.Entity;"));
        assertFalse(phase2OnlyDiff.contains("pom.xml"));

        String fullDiff = service.diffFromBaseline(workspaceDir);
        assertTrue(fullDiff.contains("+<java.version>21</java.version>"));
        assertTrue(fullDiff.contains("+import jakarta.persistence.Entity;"));
        assertTrue(fullDiff.contains("-public class OldHelper {}"));
        assertTrue(fullDiff.contains("+public class SecurityConfig {}"));
        assertEquals(fullDiff, service.diffBetweenCommits(workspaceDir, baseSha, phase2Sha));

        List<String> changedFiles = service.changedFilesFromBaseline(workspaceDir);
        assertEquals(
                List.of(
                        "pom.xml",
                        "src/main/java/Employee.java",
                        "src/main/java/OldHelper.java",
                        "src/main/java/SecurityConfig.java"
                ),
                changedFiles
        );
    }

    @Test
    void resolvesOriginHeadBaselineForClonedNonMainDefaultBranch(@TempDir Path tempDir) throws Exception {
        Path upstreamRepo = tempDir.resolve("upstream-master");
        try (Git git = Git.init()
                .setDirectory(upstreamRepo.toFile())
                .setInitialBranch("master")
                .call()) {
            Files.writeString(upstreamRepo.resolve("App.java"), "class App { int v = 8; }\n");
            git.add().addFilepattern("App.java").call();
            git.commit().setMessage("chore: legacy master").setAuthor("Dev", "dev@example.com").call();
        }

        Path workspaceDir = tempDir.resolve("cloned-ws");
        service.prepareWorkspace(upstreamRepo, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        Files.writeString(workspaceDir.resolve("App.java"), "class App { int v = 21; }\n");
        service.commitPhase(workspaceDir, "refactor: java 21");

        String diff = service.diffFromBaseline(workspaceDir);
        assertTrue(diff.contains("-class App { int v = 8; }"));
        assertTrue(diff.contains("+class App { int v = 21; }"));
        assertEquals(List.of("App.java"), service.changedFilesFromBaseline(workspaceDir));
    }

    @Test
    void resetsWorkspaceHardToEarlierCommitAndRemovesUntrackedFiles(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("source");
        Files.createDirectories(sourceDir.resolve("src/main/java"));
        Files.writeString(sourceDir.resolve("src/main/java/App.java"), "class App { int v = 1; }\n");

        Path workspaceDir = tempDir.resolve("rollback-ws");
        service.prepareWorkspace(sourceDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        String goodSha = service.headCommitSha(workspaceDir);

        // Attempt 1: bad committed edit
        Files.writeString(workspaceDir.resolve("src/main/java/App.java"), "class App { BROKEN }\n");
        Files.writeString(workspaceDir.resolve("src/main/java/ExtraBad.java"), "class ExtraBad {}\n");
        service.commitPhase(workspaceDir, "refactor(ai): repair attempt 1");

        // Uncommitted stray file + edit left behind after attempt 2
        Files.writeString(workspaceDir.resolve("src/main/java/App.java"), "class App { WORSE }\n");
        Files.writeString(workspaceDir.resolve("src/main/java/StrayHelper.java"), "class StrayHelper {}\n");

        String resetSha = service.resetToCommit(workspaceDir, goodSha);

        assertEquals(goodSha, resetSha);
        assertEquals(goodSha, service.headCommitSha(workspaceDir));
        assertEquals(
                "class App { int v = 1; }\n",
                Files.readString(workspaceDir.resolve("src/main/java/App.java")).replace("\r\n", "\n")
        );
        assertFalse(Files.exists(workspaceDir.resolve("src/main/java/ExtraBad.java")));
        assertFalse(Files.exists(workspaceDir.resolve("src/main/java/StrayHelper.java")));
        assertEquals("", service.diffFromBaseline(workspaceDir));

        try (Git git = Git.open(workspaceDir.toFile())) {
            assertTrue(git.status().call().isClean());
        }
    }

    @Test
    void rejectsUnknownOrBlankRevisionOnReset(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("source");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("App.java"), "class App {}\n");

        Path workspaceDir = tempDir.resolve("invalid-reset-ws");
        service.prepareWorkspace(sourceDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        assertThrows(IllegalArgumentException.class, () -> service.resetToCommit(workspaceDir, " "));
        assertThrows(IllegalArgumentException.class, () -> service.resetToCommit(workspaceDir, "deadbeefdeadbeef"));
    }

    @Test
    void excludesTargetBuildArtifactsFromPhaseCommits(@TempDir Path tempDir) throws Exception {
        Path sourceDir = tempDir.resolve("no-gitignore-app");
        Files.createDirectories(sourceDir.resolve("src/main/java"));
        Files.writeString(sourceDir.resolve("src/main/java/App.java"), "class App {}\n");

        Path workspaceDir = tempDir.resolve("ws-exclude");
        service.prepareWorkspace(sourceDir, workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        Files.createDirectories(workspaceDir.resolve("target/classes"));
        Files.writeString(workspaceDir.resolve("target/classes/App.class"), "bytecode");
        Files.writeString(workspaceDir.resolve("src/main/java/App.java"), "class App { int v = 21; }\n");

        assertTrue(service.commitPhase(workspaceDir, "refactor: upgrade").isPresent());
        assertEquals(List.of("src/main/java/App.java"), service.changedFilesFromBaseline(workspaceDir));
    }

    @Test
    void pushesModernizationBranchToBareOriginAndReportsRemoteMetadata(@TempDir Path tempDir) throws Exception {
        Path bareRemote = tempDir.resolve("origin.git");
        try (Git ignored = Git.init()
                .setBare(true)
                .setDirectory(bareRemote.toFile())
                .setInitialBranch("master")
                .call()) {
            // initialized empty bare remote
        }

        Path seedRepo = tempDir.resolve("seed");
        try (Git git = Git.init()
                .setDirectory(seedRepo.toFile())
                .setInitialBranch("master")
                .call()) {
            Files.writeString(seedRepo.resolve("App.java"), "class App {}\n");
            git.add().addFilepattern("App.java").call();
            git.commit().setMessage("chore: seed").setAuthor("Dev", "dev@example.com").call();
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(bareRemote.toUri().toString())).call();
            git.push().setRemote("origin").setRefSpecs(new org.eclipse.jgit.transport.RefSpec("refs/heads/master:refs/heads/master")).call();
        }

        Path workspaceDir = tempDir.resolve("push-ws");
        service.cloneToWorkspace(bareRemote.toUri().toString(), workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        assertEquals(Optional.of(bareRemote.toUri().toString()), service.remoteUrl(workspaceDir, "origin"));
        assertEquals("master", service.baselineBranch(workspaceDir));

        Files.writeString(workspaceDir.resolve("App.java"), "class App { int v = 21; }\n");
        String commitSha = service.commitPhase(workspaceDir, "refactor: java 21").orElseThrow();

        service.pushBranch(workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);
        // Second push of same commit should succeed idempotently (UP_TO_DATE)
        service.pushBranch(workspaceDir, GitWorkspaceService.DEFAULT_BRANCH);

        try (Git bareGit = Git.open(bareRemote.toFile())) {
            assertEquals(
                    commitSha,
                    bareGit.getRepository().resolve("refs/heads/" + GitWorkspaceService.DEFAULT_BRANCH).getName()
            );
        }
    }

    @Test
    void rejectsNonFastForwardPush(@TempDir Path tempDir) throws Exception {
        Path bareRemote = tempDir.resolve("origin.git");
        try (Git ignored = Git.init()
                .setBare(true)
                .setDirectory(bareRemote.toFile())
                .setInitialBranch("main")
                .call()) {
            // empty bare remote
        }

        Path seedRepo = tempDir.resolve("seed");
        try (Git git = Git.init()
                .setDirectory(seedRepo.toFile())
                .setInitialBranch("main")
                .call()) {
            Files.writeString(seedRepo.resolve("App.java"), "class App {}\n");
            git.add().addFilepattern("App.java").call();
            git.commit().setMessage("chore: init").setAuthor("Dev", "dev@example.com").call();
            git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(bareRemote.toUri().toString())).call();
            git.push().setRemote("origin").setRefSpecs(new org.eclipse.jgit.transport.RefSpec("refs/heads/main:refs/heads/main")).call();
        }

        Path wsA = tempDir.resolve("ws-a");
        Path wsB = tempDir.resolve("ws-b");
        service.cloneToWorkspace(bareRemote.toUri().toString(), wsA, GitWorkspaceService.DEFAULT_BRANCH);
        service.cloneToWorkspace(bareRemote.toUri().toString(), wsB, GitWorkspaceService.DEFAULT_BRANCH);

        Files.writeString(wsA.resolve("App.java"), "class App { int a = 1; }\n");
        service.commitPhase(wsA, "refactor: from A");
        service.pushBranch(wsA, GitWorkspaceService.DEFAULT_BRANCH);

        Files.writeString(wsB.resolve("App.java"), "class App { int b = 2; }\n");
        service.commitPhase(wsB, "refactor: from B");

        GitWorkspaceException ex = assertThrows(
                GitWorkspaceException.class,
                () -> service.pushBranch(wsB, GitWorkspaceService.DEFAULT_BRANCH)
        );
        assertTrue(ex.getMessage().contains("REJECTED_NONFASTFORWARD"));
    }

    @Test
    void appendsActionableWorkflowScopeHintOnWorkflowRejection() {
        String formatted = GitWorkspaceService.formatPushFailureReason(
                org.eclipse.jgit.transport.RemoteRefUpdate.Status.REJECTED_OTHER_REASON,
                "refusing to allow a Personal Access Token to create or update workflow without `workflow` scope"
        );
        assertTrue(formatted.contains("REJECTED_OTHER_REASON"));
        assertTrue(formatted.contains("Workflows: Read and write"));

        String generic = GitWorkspaceService.formatPushFailureReason(
                org.eclipse.jgit.transport.RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD,
                null
        );
        assertEquals("REJECTED_NONFASTFORWARD", generic);
    }
}
