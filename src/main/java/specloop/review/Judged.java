package specloop.review;

/** A finding after the verifier has looked at it. */
public record Judged(Reviewer reviewer, Finding finding, Verdict verdict, String reason) {

    public enum Verdict {
        CONFIRMED,
        /** Shown to be a false alarm. */
        WRONG,
        /** The same as another one on the list. */
        DUPLICATE,
        /** It could not be settled, so a person has to look. */
        UNCERTAIN
    }

    /** Confirmed, and important enough to send the work back. */
    public boolean mustBeFixed() {
        return verdict == Verdict.CONFIRMED && finding.mustFix();
    }

    @Override
    public String toString() {
        return finding.file() + ":" + finding.line() + " (" + reviewer.title() + ") " + finding.problem()
                + "\n  Example: " + finding.example()
                + (reason.isBlank() ? "" : "\n  Verifier: " + reason);
    }
}
