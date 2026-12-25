package app.web.dto;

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

    @Size(min = 2, max = 30, message = "Use 2 to 30 characters")
    private String firstName;

    @Size(min = 2, max = 30, message = "Use 2 to 30 characters")
    private String lastName;

    @Email(message = "Enter an address like name@example.com")
    private String email;

    @URL(message = "Enter a full link that starts with https://")
    private String profilePicture;
}
