/** Prints a greeting. */
class Greeter {

    public static void main(String[] args) {
        String text = "Hello, " + args[0] + "!";
        boolean loud = args.length > 1 && args[1].equals("--loud");
        System.out.println(loud ? text.toUpperCase() : text);
    }
}
