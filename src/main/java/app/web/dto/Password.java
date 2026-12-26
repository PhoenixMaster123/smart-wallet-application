package app.web.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The rule for every password that somebody chooses. */
@NotBlank(message = "Choose a password")
@Size(min = 6, max = 6, message = "Password must be exactly 6 characters")
@Constraint(validatedBy = {})
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Password {

    String message() default "Choose a password";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
