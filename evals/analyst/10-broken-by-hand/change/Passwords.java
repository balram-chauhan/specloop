class Passwords {

    /** What is wrong with the password, or an empty text. */
    static String problem(String name, String password) {
        if (password.equals(name)) {
            return "Too easy";
        }
        if (password.length() < 8) {
            return "Too short";
        }
        return "";
    }
}
