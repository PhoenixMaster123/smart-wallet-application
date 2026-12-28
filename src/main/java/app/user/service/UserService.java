package app.user.service;

import app.exception.RejectedException;
import app.notification.service.NotificationService;
import app.security.LoginAttempts;
import app.security.LoginProblem;
import app.security.PasswordRules;
import app.security.UserData;
import app.subscription.model.Subscription;
import app.subscription.service.SubscriptionService;
import app.user.model.User;
import app.user.model.UserRole;
import app.user.property.UserProperties;
import app.user.repository.UserRepository;
import app.wallet.model.Wallet;
import app.wallet.service.WalletService;
import app.web.dto.EditProfileRequest;
import app.web.dto.PasswordRequest;
import app.web.dto.RegisterRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class UserService implements UserDetailsService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final WalletService walletService;
    private final SubscriptionService subscriptionService;
    private final NotificationService notificationService;
    private final UserProperties userProperties;
    private final LoginAttempts loginAttempts;

    @Autowired
    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       WalletService walletService, SubscriptionService subscriptionService,
                       NotificationService notificationService, UserProperties userProperties,
                       LoginAttempts loginAttempts) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.walletService = walletService;
        this.subscriptionService = subscriptionService;
        this.notificationService = notificationService;
        this.userProperties = userProperties;
        this.loginAttempts = loginAttempts;
    }

    /////////////////////////// We don't need this anymore because Spring Security is doing it /////////////////////////
//    public User login(LoginRequest loginRequest) {
//        Optional<User> user = userRepository.findByUsername(loginRequest.getUsername());
//
//        if (user.isEmpty()) {
//            throw new RuntimeException("Incorrect username or password.");
//        }
//
//        String rawPassword = loginRequest.getPassword();
//        String hashedPassword = user.get().getPassword();
//
//        if (!passwordEncoder.matches(rawPassword, hashedPassword)) {
//            throw new RuntimeException("Incorrect username or password.");
//        }
//
//        return user.get();
//    }

    @Transactional // That means every method will be executed successfully or rollback
    @CacheEvict(value = "users", allEntries = true)
    public User register(RegisterRequest registerRequest) {
        Optional<User> userOpt = userRepository.findByUsername(registerRequest.getUsername());

        if (userOpt.isPresent()) {
            throw usernameTaken();
        }
        requireWithoutName(registerRequest.getPassword(), registerRequest.getUsername(), "password");

        User user = User.builder()
                .username(registerRequest.getUsername())
                .password(passwordEncoder.encode(registerRequest.getPassword()))
                .role(UserRole.USER)
                .country(registerRequest.getCountry())
                .active(true)
                .createdOn(LocalDateTime.now())
                .updatedOn(LocalDateTime.now())
                .build();

        user = userRepository.save(user);
        try {
            userRepository.flush();
        } catch (DataIntegrityViolationException e) {
            // Somebody else has registered it since it was looked up
            throw usernameTaken();
        }
        Wallet defaultWallet = walletService.createDefaultWallet(user);
        Subscription defaultSubscription = subscriptionService.createDefaultSubscription(user);

        user.setWallets(List.of(defaultWallet));
        user.setSubscriptions(List.of(defaultSubscription));

        log.info("User {} registered successfully", user.getUsername());

        notificationService.upsertPreference(user.getId(), false, null);

        return user;
    }

    private static RejectedException usernameTaken() {
        return new RejectedException("username", "This username is already taken. Choose another one.");
    }

    @Cacheable("users")
    public List<User> getAll() {
        return userRepository.findAll();
    }

//    public User getByUsername(String username) {
//
//        return userRepository.findByUsername(username).orElseThrow(() -> new RuntimeException("User not found"));
//    }

    public User getById(UUID id) {
        return  userRepository.findById(id).orElseThrow(() -> new RuntimeException("User by id " + id + " not found"));
    }

    /**
     * Somebody to have a payment with.
     *
     * @param field where the form that asks for the person shows the problem
     */
    public User getByUsername(String username, String field) {

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> RejectedException.unknownPerson(field, username));

        if (user.isClosed()) {
            throw RejectedException.closedAccount(field, user.getUsername());
        }
        if (!user.isActive()) {
            // That the account is deactivated is only for its owner to know
            throw new RejectedException(field, "Payments with %s are not possible at the moment.",
                    user.getUsername());
        }

        return user;
    }

    /** The same for something that nobody does with themselves. */
    public User getOther(User user, String username, String field) {

        User other = getByUsername(username, field);

        if (other.getId().equals(user.getId())) {
            throw new RejectedException(field, "This is your own username. Enter somebody else's.");
        }

        return other;
    }

//    public User getDefaultUser() {
//        return getByUsername(userProperties.getDefaultUser().getUsername());
//    }

    @CacheEvict(value = "users", allEntries = true)
    public void updateProfile(EditProfileRequest editProfileRequest, UUID id) {

        User user = getById(id);

        if (user.isClosed()) {
            throw new RejectedException("This account is closed.");
        }
        if (editProfileRequest.getEmail() != null
                && userRepository.existsByEmailAndIdNot(editProfileRequest.getEmail(), id)) {
            throw emailTaken();
        }

        user.setFirstName(editProfileRequest.getFirstName());
        user.setLastName(editProfileRequest.getLastName());
        user.setEmail(editProfileRequest.getEmail());
        user.setProfilePicture(editProfileRequest.getProfilePicture());
        user.setLanguage(editProfileRequest.getLanguage());

        try {
            userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // Somebody else has saved it since it was looked up
            throw emailTaken();
        }

        // Not before it is certain whose address it is
        if (editProfileRequest.getEmail() != null && !editProfileRequest.getEmail().isBlank()) {
            notificationService.upsertPreference(user.getId(), true, editProfileRequest.getEmail());
        } else {
            notificationService.upsertPreference(user.getId(), false, null);
        }
    }

    private static RejectedException emailTaken() {
        return new RejectedException("email", "This e-mail address is already used by another account.");
    }

    /**
     * Asks for the password once more, before something that is not for somebody
     * who only finds the browser open.
     *
     * @param field where the form shows that it is wrong
     */
    public User requirePassword(UUID id, String password, String field) {

        User user = getById(id);

        if (!loginAttempts.begin(id)) {
            throw new RejectedException(field, LoginProblem.TOO_MANY_ATTEMPTS.getMessage());
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new RejectedException(field, "This is not your password.");
        }
        loginAttempts.succeeded(id);

        return user;
    }

    @Transactional
    @CacheEvict(value = "users", allEntries = true)
    public void changePassword(UUID id, PasswordRequest passwordRequest) {

        String newPassword = passwordRequest.getNewPassword();

        if (!newPassword.equals(passwordRequest.getRepeatedPassword())) {
            throw new RejectedException("repeatedPassword", "This is not the same as the new password.");
        }
        if (newPassword.equals(passwordRequest.getCurrentPassword())) {
            throw new RejectedException("newPassword", "This is the current one. Choose another password.");
        }

        User user = requirePassword(id, passwordRequest.getCurrentPassword(), "currentPassword");

        requireWithoutName(newPassword, user.getUsername(), "newPassword");

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setUpdatedOn(LocalDateTime.now());

        userRepository.save(user);
    }

    private static void requireWithoutName(String password, String username, String field) {
        if (PasswordRules.containsName(password, username)) {
            throw new RejectedException(field, "Leave out your username. It is the first that others try.");
        }
    }

    @CacheEvict(value = "users", allEntries = true)
    public void switchStatus(UUID userId) {

        User user = getById(userId);

        if (user.isClosed()) {
            return;
        }

        // true -> false
        // false -> true
        user.setActive(!user.isActive());

        user.setUpdatedOn(LocalDateTime.now());

        userRepository.save(user);
    }

    @CacheEvict(value = "users", allEntries = true)
    public void switchRole(UUID userId) {

        User user = getById(userId);

        if (user.isClosed()) {
            return;
        }

        if (user.getRole() == UserRole.USER) {
            user.setRole(UserRole.ADMIN);
        } else {
            user.setRole(UserRole.USER);
        }

        user.setUpdatedOn(LocalDateTime.now());

        userRepository.save(user);
    }

    //  Every time with login operation, Spring Security will call this method to load the user details
    //  We this username (it can be email as well) we will fetch the user from the database
    //  Goal of this method is to load the user details from the database
    //  The return type is UserDetails which is an interface that contains the user details
    @Override
    // The identifier may be an email address rather than a username.
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        // TODO: pass the List<String> permissions through once they are modelled.
        return new UserData(user.getId(), user.getUsername(), user.getPassword(), user.getRole(), user.isActive());
    }
}
