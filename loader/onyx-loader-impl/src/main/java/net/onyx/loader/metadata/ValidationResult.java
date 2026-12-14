package net.onyx.loader.metadata;

import java.util.ArrayList;
import java.util.List;

/** Detailed validation result with errors (reject) and warnings (accept). */
public final class ValidationResult {

    public final List<String> errors = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();

    public void error(String message) {
        errors.add(message);
    }

    public void warning(String message) {
        warnings.add(message);
    }

    public boolean ok() {
        return errors.isEmpty();
    }

    public void merge(ValidationResult other) {
        errors.addAll(other.errors);
        warnings.addAll(other.warnings);
    }

    public String errorsText() {
        return String.join("; ", errors);
    }

    @Override
    public String toString() {
        return "errors=" + errors + ", warnings=" + warnings;
    }
}
