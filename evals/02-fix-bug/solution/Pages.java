import java.util.List;

/** Splits a list into pages. The first page is page 1. */
class Pages {

    static int count(List<?> items, int size) {
        return (items.size() + size - 1) / size;
    }

    static <T> List<T> page(List<T> items, int size, int number) {
        int from = (number - 1) * size;
        int to = Math.min(items.size(), from + size);
        return from >= items.size() ? List.of() : items.subList(from, to);
    }
}
