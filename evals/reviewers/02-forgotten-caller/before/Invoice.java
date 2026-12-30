/** Work is paid by the minute. */
class Invoice {

    static final int CENTS_PER_MINUTE = 150;

    static int cents(String worked) {
        return Times.parse(worked) * CENTS_PER_MINUTE;
    }
}
