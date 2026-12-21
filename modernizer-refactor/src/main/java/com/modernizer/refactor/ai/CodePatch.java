package com.modernizer.refactor.ai;

/**
 * Structured single-file code replacement produced by {@link AiRefactorAgent}.
 */
public record CodePatch(
        String filePath,
        String updatedFullFileContent,
        String explanation
) {
}
