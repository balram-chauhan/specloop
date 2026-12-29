class Receipt {

    static String print(Cart cart) {
        var text = new StringBuilder();
        for (Item item : cart.items()) {
            text.append(item.quantity()).append(" x ").append(item.name()).append(": ")
                    .append(money(item.cents() * item.quantity())).append('\n');
        }
        return text.append("Total: ").append(money(cart.totalCents())).append('\n').toString();
    }

    private static String money(int cents) {
        return "%d.%02d".formatted(cents / 100, cents % 100);
    }
}
