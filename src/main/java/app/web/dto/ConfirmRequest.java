package app.web.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The password, once more, before something that is not for everybody who finds the browser open. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConfirmRequest {

    @NotBlank(message = "Enter your password")
    private String password;
}
