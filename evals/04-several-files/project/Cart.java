import java.util.ArrayList;
import java.util.List;

class Cart {

    private final List<Item> items = new ArrayList<>();

    void add(Item item) {
        items.add(item);
    }

    List<Item> items() {
        return items;
    }

    int totalCents() {
        return items.stream().mapToInt(item -> item.cents() * item.quantity()).sum();
    }
}
