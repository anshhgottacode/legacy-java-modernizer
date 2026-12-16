package com.modernizer.git.prototype;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JGitBranchAndDiffPrototypeTest {

    @Test
    void createsFeatureBranchAndPrintsUnifiedDiff(@TempDir Path tempRepoDir) throws Exception {
        Path employeeFile = tempRepoDir.resolve("Employee.java");

        try (Git git = Git.init()
                .setDirectory(tempRepoDir.toFile())
                .setInitialBranch("main")
                .call()) {

            Files.writeString(employeeFile, """
                    package com.legacy.employee.model;

                    import javax.persistence.Entity;

                    @Entity
                    public class Employee {
                    }
                    """);

            git.add().addFilepattern("Employee.java").call();
            RevCommit baseCommit = git.commit()
                    .setMessage("chore: baseline legacy Employee")
                    .setAuthor("Partner B", "partnerb@example.com")
                    .call();

            git.checkout()
                    .setCreateBranch(true)
                    .setName("feat/modernize-employee")
                    .call();

            assertEquals("feat/modernize-employee", git.getRepository().getBranch());

            Files.writeString(employeeFile, """
                    package com.legacy.employee.model;

                    import jakarta.persistence.Entity;

                    @Entity
                    public class Employee {
                    }
                    """);

            // 1. Working-tree diff (unstaged change vs index/HEAD)
            ByteArrayOutputStream workingTreeDiff = new ByteArrayOutputStream();
            git.diff().setOutputStream(workingTreeDiff).call();
            String unstagedDiffText = workingTreeDiff.toString(StandardCharsets.UTF_8);

            System.out.println("=== JGit Working-Tree Diff ===");
            System.out.println(unstagedDiffText);

            assertTrue(unstagedDiffText.contains("-import javax.persistence.Entity;"));
            assertTrue(unstagedDiffText.contains("+import jakarta.persistence.Entity;"));

            // 2. Commit on feature branch and diff main^{tree} vs feature^{tree}
            git.add().addFilepattern("Employee.java").call();
            RevCommit featureCommit = git.commit()
                    .setMessage("refactor: migrate javax.persistence to jakarta.persistence")
                    .setAuthor("Partner B", "partnerb@example.com")
                    .call();

            String branchDiffText = diffCommits(git, baseCommit.getId(), featureCommit.getId());
            System.out.println("=== JGit Branch Commit Diff (main..feat/modernize-employee) ===");
            System.out.println(branchDiffText);

            assertTrue(branchDiffText.contains("-import javax.persistence.Entity;"));
            assertTrue(branchDiffText.contains("+import jakarta.persistence.Entity;"));
        }
    }

    @Test
    void capturesAddedModifiedAndDeletedFilesAsDiffEntries(@TempDir Path tempRepoDir) throws Exception {
        Path employeeFile = tempRepoDir.resolve("Employee.java");
        Path legacyHelperFile = tempRepoDir.resolve("LegacyHelper.java");
        Path securityConfigFile = tempRepoDir.resolve("SecurityFilterChainConfig.java");

        try (Git git = Git.init()
                .setDirectory(tempRepoDir.toFile())
                .setInitialBranch("main")
                .call()) {

            Files.writeString(employeeFile, "import javax.persistence.Entity;\npublic class Employee {}\n");
            Files.writeString(legacyHelperFile, "public class LegacyHelper {}\n");

            git.add().addFilepattern(".").call();
            RevCommit baseCommit = git.commit()
                    .setMessage("chore: baseline files")
                    .setAuthor("Partner B", "partnerb@example.com")
                    .call();

            git.checkout().setCreateBranch(true).setName("feat/mixed-changes").call();

            // Modify one tracked file, delete one tracked file, and add one untracked file
            Files.writeString(employeeFile, "import jakarta.persistence.Entity;\npublic class Employee {}\n");
            Files.delete(legacyHelperFile);
            Files.writeString(securityConfigFile, "public class SecurityFilterChainConfig {}\n");

            // JGit's FileTreeIterator includes untracked files in git.diff() (unlike CLI git diff),
            // while git.status() distinguishes untracked new files from modified/missing tracked files.
            assertTrue(git.status().call().getUntracked().contains("SecurityFilterChainConfig.java"));
            List<DiffEntry> workingTreeEntries = git.diff().setShowNameAndStatusOnly(true).call();
            assertEquals(3, workingTreeEntries.size());

            // Stage new/modified files and stage deletions (setUpdate(true)), then commit
            git.add().addFilepattern(".").call();
            git.add().setUpdate(true).addFilepattern(".").call();
            RevCommit featureCommit = git.commit()
                    .setMessage("refactor: add security config, update employee, remove legacy helper")
                    .setAuthor("Partner B", "partnerb@example.com")
                    .call();

            List<DiffEntry> commitEntries = listDiffEntries(git, baseCommit.getId(), featureCommit.getId());
            Map<String, DiffEntry.ChangeType> changeByPath = commitEntries.stream()
                    .collect(Collectors.toMap(
                            entry -> entry.getChangeType() == DiffEntry.ChangeType.DELETE
                                    ? entry.getOldPath()
                                    : entry.getNewPath(),
                            DiffEntry::getChangeType
                    ));

            System.out.println("=== JGit DiffEntry Summary ===");
            changeByPath.forEach((path, type) -> System.out.println(type + " -> " + path));

            assertEquals(DiffEntry.ChangeType.MODIFY, changeByPath.get("Employee.java"));
            assertEquals(DiffEntry.ChangeType.DELETE, changeByPath.get("LegacyHelper.java"));
            assertEquals(DiffEntry.ChangeType.ADD, changeByPath.get("SecurityFilterChainConfig.java"));
        }
    }

    private static List<DiffEntry> listDiffEntries(Git git, ObjectId oldCommitId, ObjectId newCommitId) throws Exception {
        return runCommitDiff(git, oldCommitId, newCommitId, true, null);
    }

    private static String diffCommits(Git git, ObjectId oldCommitId, ObjectId newCommitId) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        runCommitDiff(git, oldCommitId, newCommitId, false, out);
        return out.toString(StandardCharsets.UTF_8);
    }

    private static List<DiffEntry> runCommitDiff(
            Git git,
            ObjectId oldCommitId,
            ObjectId newCommitId,
            boolean nameStatusOnly,
            ByteArrayOutputStream out) throws Exception {
        Repository repo = git.getRepository();
        try (ObjectReader reader = repo.newObjectReader();
             RevWalk revWalk = new RevWalk(repo)) {
            CanonicalTreeParser oldTree = new CanonicalTreeParser();
            oldTree.reset(reader, revWalk.parseCommit(oldCommitId).getTree());

            CanonicalTreeParser newTree = new CanonicalTreeParser();
            newTree.reset(reader, revWalk.parseCommit(newCommitId).getTree());

            var diffCommand = git.diff()
                    .setOldTree(oldTree)
                    .setNewTree(newTree)
                    .setShowNameAndStatusOnly(nameStatusOnly);
            if (out != null) {
                diffCommand.setOutputStream(out);
            }
            return diffCommand.call();
        }
    }
}
