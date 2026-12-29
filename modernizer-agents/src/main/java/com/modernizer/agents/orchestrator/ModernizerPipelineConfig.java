package com.modernizer.agents.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.agents.reviewer.AstIntegrityCheckerAdapter;
import com.modernizer.agents.reviewer.ReviewerAgent;
import com.modernizer.agents.reviewer.SemanticDiffReviewer;
import com.modernizer.agents.reviewer.TestIntegrityChecker;
import com.modernizer.core.metrics.LlmUsageTracker;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import com.modernizer.scanner.AstIntegrityChecker;
import org.springframework.ai.chat.client.ChatClient;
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
    @ConditionalOnMissingBean(LlmUsageTracker.class)
    public LlmUsageTracker llmUsageTracker() {
        return new LlmUsageTracker();
    }

    @Bean
    @ConditionalOnMissingBean(GitWorkspaceService.class)
    public GitWorkspaceService gitWorkspaceService() {
        return new GitWorkspaceService();
    }

    @Bean
    @ConditionalOnMissingBean(AiRefactorAgent.class)
    public AiRefactorAgent aiRefactorAgent(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            LlmUsageTracker usageTracker
    ) {
        return new AiRefactorAgent(chatClientBuilder, objectMapper, usageTracker);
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
            GitWorkspaceService gitWorkspaceService,
            LlmUsageTracker usageTracker
    ) {
        return new SemanticDiffReviewer(chatClientBuilder, objectMapper, gitWorkspaceService, usageTracker);
    }

    @Bean
    @ConditionalOnMissingBean(TestIntegrityChecker.class)
    public TestIntegrityChecker testIntegrityChecker() {
        return new AstIntegrityCheckerAdapter(new AstIntegrityChecker());
    }

    @Bean
    @ConditionalOnMissingBean(ReviewerAgent.class)
    public ReviewerAgent reviewerAgent(
            TestIntegrityChecker testIntegrityChecker,
            GitWorkspaceService gitWorkspaceService,
            SemanticDiffReviewer semanticDiffReviewer
    ) {
        return new ReviewerAgent(testIntegrityChecker, gitWorkspaceService, semanticDiffReviewer);
    }
}
