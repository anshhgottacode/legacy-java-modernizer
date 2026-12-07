package com.modernizer.core.model;

/**
 * Categories of migration issues detected by the static code scanner.
 */
public enum IssueCategory {
    JAVAX_NAMESPACE,
    REMOVED_JDK_API,
    SPRING_SECURITY_5,
    POM_DEPENDENCY,
    DEPRECATED_PROP
}
