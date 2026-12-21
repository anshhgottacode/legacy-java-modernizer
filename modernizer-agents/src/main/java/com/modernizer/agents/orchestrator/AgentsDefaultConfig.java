package com.modernizer.agents.orchestrator;

import com.modernizer.agents.orchestrator.MigrationOrchestratorService.PipelineHooks;
import com.modernizer.core.mock.MockCodeScanner;
import com.modernizer.core.mock.MockTestRunner;
import com.modernizer.core.model.MigrationPlan;
import com.modernizer.core.model.ReviewDecision;
import com.modernizer.core.model.RiskLevel;
import com.modernizer.core.port.CodeScanner;
import com.modernizer.core.port.TestRunner;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.openrewrite.OpenRewriteResult;
import com.modernizer.refactor.openrewrite.OpenRewriteRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Provides Week 3 mock {@link CodeScanner} and {@link TestRunner} beans until
 * Partner A's real scanner and Docker sandbox implementations are registered,
 * plus default {@link PipelineHooks} wiring any available {@link OpenRewriteRunner}.
 */
@Configuration
public class AgentsDefaultConfig {

    @Bean
    @ConditionalOnMissingBean(CodeScanner.class)
    public CodeScanner mockCodeScanner() {
        return new MockCodeScanner();
    }

    @Bean
    @ConditionalOnMissingBean(TestRunner.class)
    public TestRunner mockTestRunner() {
        return new MockTestRunner();
    }

    @Bean
    @ConditionalOnMissingBean(PipelineHooks.class)
    public PipelineHooks defaultPipelineHooks(
            ObjectProvider<OpenRewriteRunner> openRewriteRunnerProvider,
            ObjectProvider<AiRepairPipelineStep> aiRepairStepProvider,
            ObjectProvider<GitWorkspaceService> gitWorkspaceServiceProvider
    ) {
        OpenRewriteRunner openRewriteRunner = openRewriteRunnerProvider.getIfAvailable();
        AiRepairPipelineStep aiRepairStep = aiRepairStepProvider.getIfAvailable();
        GitWorkspaceService gitWorkspaceService = gitWorkspaceServiceProvider.getIfAvailable();

        BiConsumer<Path, MigrationPlan> deterministicRefactor = openRewriteRunner == null
                ? (repo, plan) -> {}
                : (repo, plan) -> {
                    OpenRewriteResult result = openRewriteRunner.applyPlan(repo, plan);
                    if (!result.success()) {
                        throw new IllegalStateException(
                                "OpenRewrite deterministic refactor failed with exit code "
                                        + result.exitCode() + ": " + result.logOutput()
                        );
                    }
                    if (gitWorkspaceService != null && Files.isDirectory(repo.resolve(".git"))) {
                        gitWorkspaceService.commitPhase(repo, "refactor(openrewrite): deterministic migration");
                    }
                };
        MigrationOrchestratorService.RepairStep aiRepair = aiRepairStep == null
                ? (repo, plan, failure, attempt) -> {}
                : aiRepairStep;
        return new PipelineHooks(
                deterministicRefactor,
                aiRepair,
                (repo, manifest, plan, result) -> new ReviewDecision(true, RiskLevel.LOW, List.of(), List.of()),
                (repo, plan, result, decision) -> "stub://pr/week3-dry-run"
        );
    }
}
