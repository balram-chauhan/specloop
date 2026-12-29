class Receipt {

    static String print(Cart cart) {
        var text = new StringBuilder();
        for (Item item : cart.items()) {
            text.append(item.quantity()).append(" x ").append(item.name()).append(": ")
                    .append(money(item.cents() * item.quantity())).append('\n');
        }
        if (cart.discount() > 0) {
            text.append("Discount ").append(cart.discount()).append("%: -")
                    .append(money(cart.discountCents())).append('\n');
        }
        return text.append("Total: ").append(money(cart.totalCents())).append('\n').toString();
    }

    private static String money(int cents) {
        return "%d.%02d".formatted(cents / 100, cents % 100);
    }
}
