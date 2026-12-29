package com.modernizer.agents.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.agents.reviewer.ReviewerAgent;
import com.modernizer.agents.reviewer.SemanticDiffReviewer;
import com.modernizer.agents.reviewer.TestIntegrityChecker;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration registering Partner B's {@link GitWorkspaceService},
 * {@link AiRefactorAgent}, {@link AiRepairPipelineStep}, {@link SemanticDiffReviewer},
 * and {@link ReviewerAgent} beans for {@link AgentsDefaultConfig#defaultPipelineHooks}.
 */
@Configuration
public class ModernizerPipelineConfig {

    @Bean
    @ConditionalOnMissingBean(GitWorkspaceService.class)
    public GitWorkspaceService gitWorkspaceService() {
        return new GitWorkspaceService();
    }

    @Bean
    @ConditionalOnMissingBean(AiRefactorAgent.class)
    public AiRefactorAgent aiRefactorAgent(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        return new AiRefactorAgent(chatClientBuilder, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(AiRepairPipelineStep.class)
    public AiRepairPipelineStep aiRepairPipelineStep(
            AiRefactorAgent aiRefactorAgent,
            GitWorkspaceService gitWorkspaceService
    ) {
        return new AiRepairPipelineStep(aiRefactorAgent, gitWorkspaceService);
    }

    @Bean
    @ConditionalOnMissingBean(SemanticDiffReviewer.class)
    public SemanticDiffReviewer semanticDiffReviewer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            GitWorkspaceService gitWorkspaceService
    ) {
        return new SemanticDiffReviewer(chatClientBuilder, objectMapper, gitWorkspaceService);
    }

    @Bean
    @ConditionalOnMissingBean(ReviewerAgent.class)
    public ReviewerAgent reviewerAgent(
            ObjectProvider<TestIntegrityChecker> testIntegrityCheckerProvider,
            GitWorkspaceService gitWorkspaceService,
            SemanticDiffReviewer semanticDiffReviewer
    ) {
        // Fail closed when Partner A's AstIntegrityChecker adapter is not yet registered.
        TestIntegrityChecker checker = testIntegrityCheckerProvider.getIfAvailable(() -> (repo, manifest) -> null);
        return new ReviewerAgent(checker, gitWorkspaceService, semanticDiffReviewer);
    }
}
