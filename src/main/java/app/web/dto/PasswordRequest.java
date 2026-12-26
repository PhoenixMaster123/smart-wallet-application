package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PasswordRequest {

    @NotBlank(message = "Enter your current password")
    private String currentPassword;

    @Password
    private String newPassword;

    /** Nobody sees what they type, and a mistake would keep them out. */
    private String repeatedPassword;
}
