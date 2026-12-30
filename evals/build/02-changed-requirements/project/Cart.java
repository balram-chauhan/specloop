import java.util.List;

/** Amounts are in cents. */
class Cart {

    static int total(List<Integer> prices) {
        int sum = prices.stream().mapToInt(Integer::intValue).sum();
        return sum > 10000 ? sum * 90 / 100 : sum;
    }
}
