package com.modernizer.agents.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.modernizer.git.GitWorkspaceService;
import com.modernizer.refactor.ai.AiRefactorAgent;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration registering Partner B's {@link GitWorkspaceService},
 * {@link AiRefactorAgent}, and {@link AiRepairPipelineStep} beans for
 * {@link AgentsDefaultConfig#defaultPipelineHooks}.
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
}
