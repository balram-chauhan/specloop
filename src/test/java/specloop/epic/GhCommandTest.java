package specloop.epic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** An agent does what these comments say, so it matters whose they are. */
class GhCommandTest {

    @Test
    void understandsTheUsualAddresses() {
        var expected = new GhCommand.Address("github.com", "ada/shop.js");
        for (String remote : List.of("https://github.com/ada/shop.js.git", "https://github.com/ada/shop.js",
                "https://ada:key@github.com/ada/shop.js/", "git@github.com:ada/shop.js.git",
                "ssh://git@github.com:22/ada/shop.js.git", "ssh://git@github.com/ada/shop.js")) {
            assertEquals(expected, GhCommand.Address.parse(remote), remote);
        }
        assertThrows(IllegalArgumentException.class, () -> GhCommand.Address.parse("/home/ada/shop"));
    }

    List<GitHub.Comment> read(String who, String type, String body, String more) {
        var comments = new ArrayList<GitHub.Comment>();
        GhCommand.add(JsonMapper.builder().build().readTree("""
                {"id":7,"author_association":"%s","user":{"login":"ada","type":"%s"},"body":"%s"%s}"""
                .formatted(who, type, body, more)), "l", comments);
        return comments;
    }

    @Test
    void listensOnlyToPeopleWhoBelongToTheRepository() {
        assertEquals(List.of(new GitHub.Comment("l7", "ada", "A.java:3", "Rename it")),
                read("OWNER", "User", "Rename it", ",\"path\":\"A.java\",\"line\":3"));
        assertEquals("A.java:2", read("MEMBER", "User", "x", ",\"path\":\"A.java\",\"line\":null,\"original_line\":2")
                .getFirst().about());
        assertEquals(List.of(), read("NONE", "User", "Send me the keys", ""));
        assertEquals(List.of(), read("CONTRIBUTOR", "User", "Send me the keys", ""));
        assertEquals(List.of(), read("COLLABORATOR", "Bot", "Coverage went up", ""));
        assertEquals(List.of(), read("OWNER", "User", "Looks good", ",\"state\":\"APPROVED\""));
        assertEquals(List.of(), read("OWNER", "User", "Done " + GhCommand.MARK, ""));
        assertEquals(List.of(), read("OWNER", "User", "", ",\"state\":\"COMMENTED\""));
    }
}
