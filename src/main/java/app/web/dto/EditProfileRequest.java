package app.web.dto;

import app.language.Language;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.validator.constraints.URL;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EditProfileRequest {

    @Size(max = 30, message = "Use at most 30 characters")
    private String firstName;

    @Size(max = 30, message = "Use at most 30 characters")
    private String lastName;

    @Email(message = "Enter an address like name@example.com")
    @Size(max = 254, message = "Use at most 254 characters")
    private String email;

    @URL(protocol = "https", message = "Enter a full link that starts with https://")
    @Size(max = 255, message = "This link is too long. Use one with at most 255 characters.")
    private String profilePicture;

    /** Null for the one that the browser asks for. */
    private Language language;
}
