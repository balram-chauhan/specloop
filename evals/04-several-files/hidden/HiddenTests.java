class HiddenTests {

    public static void main(String[] args) {
        var cart = new Cart();
        cart.add(new Item("Tea", 350, 2));
        cart.add(new Item("Cup", 355, 1));
        check("2 x Tea: 7.00\n1 x Cup: 3.55\nTotal: 10.55\n", Receipt.print(cart));
        cart.setDiscount(10);
        check(950, cart.totalCents());
        check("2 x Tea: 7.00\n1 x Cup: 3.55\nDiscount 10%: -1.05\nTotal: 9.50\n", Receipt.print(cart));
        cart.setDiscount(100);
        check(0, cart.totalCents());
        cart.setDiscount(0);
        check("2 x Tea: 7.00\n1 x Cup: 3.55\nTotal: 10.55\n", Receipt.print(cart));
        checkRefused(() -> cart.setDiscount(-1));
        checkRefused(() -> cart.setDiscount(101));
        System.out.println("All passed.");
    }

    static void check(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }

    static void checkRefused(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("expected an IllegalArgumentException");
    }
}
