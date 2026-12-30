import java.util.List;

/** Amounts are in cents. */
class Cart {

    static int total(List<Integer> prices) {
        if (prices.size() > 20) {
            throw new IllegalArgumentException("Too many items");
        }
        int sum = prices.stream().mapToInt(Integer::intValue).sum();
        return sum >= 10000 ? sum * 85 / 100 : sum;
    }
}
