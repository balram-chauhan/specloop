/** Prints a greeting. */
class Greeter {

    public static void main(String[] args) {
        System.out.println(greeting(args[0]));
    }

    static String greeting(String name) {
        return "Hello, %s!".formatted(name);
    }
}
