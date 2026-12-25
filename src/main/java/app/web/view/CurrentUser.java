package app.web.view;

import lombok.Builder;
import lombok.Value;

import java.util.UUID;

/** What the page frame shows about whoever is signed in. */
@Value
@Builder
public class CurrentUser {

    UUID id;

    String username;

    /** The full name, or the username until a name is given. */
    String displayName;

    String picture;

    String plan;
}
