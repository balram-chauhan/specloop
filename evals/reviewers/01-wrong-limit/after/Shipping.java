/** Amounts are in cents. */
class Shipping {

    static final int PRICE = 490;
    static final int FREE_FROM = 5000;

    static int cost(int total) {
        return total > FREE_FROM ? 0 : PRICE;
    }
}
