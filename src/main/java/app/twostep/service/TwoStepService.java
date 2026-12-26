package app.twostep.service;

import app.event.AccountClosed;
import app.exception.RejectedException;
import app.security.LoginProblem;
import app.twostep.model.AuthenticatorKey;
import app.twostep.model.TwoStep;
import app.twostep.repository.TwoStepRepository;
import app.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Turns the second step of a login on and off, and checks its codes. */
@Service
public class TwoStepService {

    private static final String ALREADY_ON = "Two-step login is already on.";

    private static final int RECOVERY_CODES = 8;

    /** Only digits, because the field for it opens a phone's keypad. More than an app shows, to tell them apart. */
    private static final String RECOVERY_CODE = "%05d %05d";
    private static final int HALF = 100_000;
    private static final int RECOVERY_DIGITS = 10;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final TwoStepRepository twoStepRepository;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Autowired
    public TwoStepService(TwoStepRepository twoStepRepository, UserService userService,
                          PasswordEncoder passwordEncoder, Clock clock) {
        this.twoStepRepository = twoStepRepository;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public boolean isOn(UUID userId) {
        return twoStepRepository.existsByOwnerId(userId);
    }

    public Optional<TwoStep> find(UUID userId) {
        return twoStepRepository.findByOwnerId(userId);
    }

    /** With the password, so that nobody who finds a browser open can lock its owner out with their own phone. */
    public AuthenticatorKey createKey(UUID userId, String password) {
        userService.requirePassword(userId, password, "password");

        return AuthenticatorKey.create();
    }

    /**
     * @param code shows that the key has arrived in the app. Without that, the next login could fail
     * @return the recovery codes. Nobody can read them again later
     */
    @Transactional
    public List<String> turnOn(UUID userId, AuthenticatorKey key, String code) {

        if (isOn(userId)) {
            throw new RejectedException(ALREADY_ON);
        }

        TwoStep twoStep = TwoStep.builder()
                .owner(userService.getById(userId))
                .secret(key.secret())
                .createdOn(LocalDateTime.now(clock))
                .build();

        if (!twoStep.accepts(withoutSpaces(code), clock.instant())) {
            throw new RejectedException("code", LoginProblem.WRONG_CODE.getMessage());
        }

        List<String> recoveryCodes = giveRecoveryCodes(twoStep);
        try {
            twoStepRepository.saveAndFlush(twoStep);
        } catch (DataIntegrityViolationException anotherWasFaster) {
            throw new RejectedException(ALREADY_ON);
        }
        return recoveryCodes;
    }

    @Transactional
    public void turnOff(UUID userId, String password) {

        Optional<TwoStep> twoStep = twoStepRepository.lockByOwnerId(userId);
        userService.requirePassword(userId, password, "password");

        twoStep.ifPresent(twoStepRepository::delete);
    }

    @EventListener
    public void on(AccountClosed event) {
        twoStepRepository.deleteAllByOwnerId(event.userId());
    }

    /** @return new recovery codes. The ones from before do not work any more */
    @Transactional
    public List<String> renewRecoveryCodes(UUID userId, String password) {

        // Locked first: what is read before that could be out of date
        Optional<TwoStep> twoStep = twoStepRepository.lockByOwnerId(userId);
        userService.requirePassword(userId, password, "password");

        return twoStep.map(this::giveRecoveryCodes).orElseThrow(() ->
                new RejectedException("Two-step login is off, so there are no recovery codes."));
    }

    /** Whether the app of this person shows the code, or it is one of their recovery codes. Each works once. */
    @Transactional
    public boolean accepts(UUID userId, String typed) {

        String code = withoutSpaces(typed);

        return twoStepRepository.lockByOwnerId(userId)
                .map(twoStep -> twoStep.accepts(code, clock.instant()) || useRecoveryCode(twoStep, code))
                .orElse(false);
    }

    private boolean useRecoveryCode(TwoStep twoStep, String code) {
        return code.length() == RECOVERY_DIGITS
                && twoStep.getRecoveryCodes().removeIf(hashed -> passwordEncoder.matches(code, hashed));
    }

    private List<String> giveRecoveryCodes(TwoStep twoStep) {

        List<String> codes = Stream.generate(TwoStepService::randomCode).distinct().limit(RECOVERY_CODES).toList();

        twoStep.getRecoveryCodes().clear();
        twoStep.getRecoveryCodes().addAll(codes.stream()
                .map(code -> passwordEncoder.encode(withoutSpaces(code)))
                .collect(Collectors.toSet()));

        return codes;
    }

    private static String randomCode() {
        return String.format(Locale.ROOT, RECOVERY_CODE, RANDOM.nextInt(HALF), RANDOM.nextInt(HALF));
    }

    private static String withoutSpaces(String code) {
        return code.replaceAll("\\s", "");
    }
}
