package app.web.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** For every password that somebody chooses. Those that exist already do not have to follow it. */
@Constraint(validatedBy = PasswordCheck.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Password {

    String message() default "Choose a password";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
