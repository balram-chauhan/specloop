import java.util.List;

class Tests {

    public static void main(String[] args) throws Exception {
        check(List.of("git", "log", "--oneline", "refs/heads/main"), History.command("main")); // REQ-001.1
        check("Bad branch name", problem("main; rm -r x")); // REQ-001.2
        check("Bad branch name", problem("../main")); // REQ-001.2
        check("Bad branch name", problem("")); // REQ-001.2
        System.out.println("All passed.");
    }

    static String problem(String branch) {
        try {
            History.command(branch);
            return "";
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
