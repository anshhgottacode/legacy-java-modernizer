package com.modernizer.git;

/**
 * Unchecked wrapper for JGit and filesystem failures during workspace management.
 */
public class GitWorkspaceException extends RuntimeException {

    public GitWorkspaceException(String message) {
        super(message);
    }

    public GitWorkspaceException(String message, Throwable cause) {
        super(message, cause);
    }
}
