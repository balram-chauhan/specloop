/** What it costs to send an order. */
class Shipping {

    /** Orders above 75.00 are sent free of charge. */
    static int cents(int orderCents) {
        return orderCents > 7500 ? 0 : 495;
    }
}
