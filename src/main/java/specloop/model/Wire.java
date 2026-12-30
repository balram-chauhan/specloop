package specloop.model;

/**
 * Sees what really goes to the provider and what comes back, below everything that Spring AI and the
 * provider's library do. It never gets the headers, because one of them holds your key.
 */
public interface Wire {

    void sent(String url, String body);

    void received(int status, String body);
}
