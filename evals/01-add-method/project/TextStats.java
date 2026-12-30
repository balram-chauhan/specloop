class TextStats {

    /** Counts words, which are separated by any white space. */
    static int words(String text) {
        return text.isBlank() ? 0 : text.strip().split("\\s+").length;
    }
}
