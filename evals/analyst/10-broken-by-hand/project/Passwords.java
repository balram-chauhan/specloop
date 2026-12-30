class Passwords {

    /** What is wrong with the password, or an empty text. */
    static String problem(String name, String password) {
        if (password.length() < 12) {
            return "Too short";
        }
        if (password.equals(name)) {
            return "Too easy";
        }
        return "";
    }
}
