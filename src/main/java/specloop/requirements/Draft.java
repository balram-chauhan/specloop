package specloop.requirements;

import java.util.List;

/** Requirements that are not approved yet, with what the analyst was not sure about. */
public record Draft(Requirements requirements, List<String> assumptions, List<String> questions) {}
