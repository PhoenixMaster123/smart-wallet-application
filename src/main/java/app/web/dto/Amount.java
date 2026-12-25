package app.web.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An amount of money somebody typed. Without the limit on decimals, sending
 * 0.005 would take half a cent and round up to a whole one on the other side.
 */
@NotNull(message = "Enter an amount")
@Positive(message = "Enter an amount above zero")
@Digits(integer = 9, fraction = 2, message = "Enter an amount like 12.50, with at most two decimals")
@Constraint(validatedBy = {})
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Amount {

    String message() default "Enter an amount";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
