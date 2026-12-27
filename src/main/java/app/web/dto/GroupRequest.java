package app.web.dto;

import app.utils.Usernames;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Currency;
import java.util.List;

/** A new group that shares its bills, or another name for one. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupRequest {

    @NotBlank(message = "Give the group a name")
    @Size(max = 30, message = "Use at most 30 characters")
    private String name;

    /** Only for a new group. */
    private Currency currency;

    /** Only for a new group: those to invite at once, with commas or spaces between their usernames. */
    private String people;

    public List<String> getNames() {
        return Usernames.of(people);
    }
}
