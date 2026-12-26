package app.web.dto;

import app.security.PasswordRules;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Turns what is wrong with a password into the message at its field. */
public class PasswordCheck implements ConstraintValidator<Password, String> {

    @Override
    public boolean isValid(String password, ConstraintValidatorContext context) {

        String problem = PasswordRules.findProblem(password);
        if (problem == null) {
            return true;
        }

        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(problem).addConstraintViolation();

        return false;
    }
}
