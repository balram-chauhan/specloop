class TextStats {

    /** Counts words, which are separated by any white space. */
    static int words(String text) {
        return text.isBlank() ? 0 : text.strip().split("\\s+").length;
    }

    /** The longest word, or the first of them if several are equally long. */
    static String longestWord(String text) {
        String longest = "";
        for (String word : text.strip().split("\\s+")) {
            if (word.length() > longest.length()) {
                longest = word;
            }
        }
        return longest;
    }
}
