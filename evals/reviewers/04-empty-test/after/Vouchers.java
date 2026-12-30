import java.util.Map;

class Vouchers {

    static final Map<String, Integer> PERCENT = Map.of("SPRING", 10, "SUMMER", 20);

    static int apply(String voucher, int cents) {
        if (!PERCENT.containsKey(voucher)) {
            throw new IllegalArgumentException("Unknown voucher");
        }
        return cents - cents * PERCENT.get(voucher) / 100;
    }
}
