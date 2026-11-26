package full;

/** CiImageIT fixture. */
public final class Greeter {

    private Greeter() {
    }

    /**
     * Greets someone.
     *
     * @param name who to greet
     * @return the greeting
     */
    public static String greet(String name) {
        return "Hello, " + name;
    }
}
