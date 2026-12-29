/** What it costs to send an order. */
class Shipping {

    /** Orders of 50.00 or more are sent free of charge. */
    static int cents(int orderCents) {
        return orderCents >= 5000 ? 0 : 495;
    }
}
