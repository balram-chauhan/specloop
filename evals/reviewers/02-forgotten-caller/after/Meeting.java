class Meeting {

    private final String length;

    Meeting(String length) {
        this.length = length;
    }

    boolean isLong() {
        return Times.parse(length) > 60 * 60;
    }
}
