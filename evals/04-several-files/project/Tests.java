class Tests {

    public static void main(String[] args) {
        var cart = new Cart();
        cart.add(new Item("Tea", 350, 2));
        check(700, cart.totalCents());
        check("2 x Tea: 7.00\nTotal: 7.00\n", Receipt.print(cart));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
