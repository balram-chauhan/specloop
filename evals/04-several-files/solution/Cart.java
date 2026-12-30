import java.util.ArrayList;
import java.util.List;

class Cart {

    private final List<Item> items = new ArrayList<>();
    private int discount;

    void add(Item item) {
        items.add(item);
    }

    List<Item> items() {
        return items;
    }

    int discount() {
        return discount;
    }

    void setDiscount(int percent) {
        if (percent < 0 || percent > 100) {
            throw new IllegalArgumentException("Not a percentage: " + percent);
        }
        discount = percent;
    }

    int discountCents() {
        return fullCents() * discount / 100;
    }

    private int fullCents() {
        return items.stream().mapToInt(item -> item.cents() * item.quantity()).sum();
    }

    int totalCents() {
        return fullCents() - discountCents();
    }
}
