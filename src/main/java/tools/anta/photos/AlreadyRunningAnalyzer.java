package tools.anta.photos;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Turns a second start into a readable message instead of a stack trace. */
class AlreadyRunningAnalyzer extends AbstractFailureAnalyzer<BundledPostgres.AlreadyRunning> {
    @Override
    protected FailureAnalysis analyze(Throwable root, BundledPostgres.AlreadyRunning cause) {
        return new FailureAnalysis(cause.getMessage(), "Use the window that is already open, or close it first.", cause);
    }
}
