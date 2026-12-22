package io.github.lrobles917.servercraft.server;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Everything the preflight found before Start. Startable means: no blocking issue, so
 * the button may proceed (warnings still show, with a confirmation).
 *
 * @param issues every finding, blocking first in the window's listing
 */
public record PreflightReport(List<PreflightIssue> issues) {

    public PreflightReport {
        issues = List.copyOf(issues);
    }

    /**
     * @return true when no blocking issue stands in Start's way
     */
    public boolean isStartable() {
        return issues.stream().noneMatch(issue -> issue.severity() == PreflightSeverity.BLOCKING);
    }

    /**
     * @return the issues that stop Start
     */
    public List<PreflightIssue> getBlockingIssues() {
        return getIssuesWithSeverity(PreflightSeverity.BLOCKING);
    }

    /**
     * @return the issues worth knowing but not in the way
     */
    public List<PreflightIssue> getWarnings() {
        return getIssuesWithSeverity(PreflightSeverity.WARNING);
    }

    private List<PreflightIssue> getIssuesWithSeverity(final PreflightSeverity severity) {
        return issues.stream()
                .filter(issue -> issue.severity() == severity)
                .collect(Collectors.toList());
    }
}
