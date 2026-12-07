package com.modernizer.core.model;

/**
 * Structured javac compilation error parsed from Maven build logs.
 */
public record CompilerError(
        String filePath,
        int lineNumber,
        int columnNumber,
        String message
) {
}
