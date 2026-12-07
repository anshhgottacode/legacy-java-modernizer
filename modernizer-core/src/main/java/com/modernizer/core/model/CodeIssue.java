package com.modernizer.core.model;

/**
 * Single migration issue identified in a legacy repository.
 */
public record CodeIssue(
        String filePath,
        int lineNumber,
        IssueCategory category,
        String symbol,
        String description
) {
}
