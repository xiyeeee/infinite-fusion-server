package com.xiye.infinitefusion.auth;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final TokenService tokens;

    public AuthService(UserRepository users, PasswordEncoder passwords, TokenService tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    @Transactional
    public LoginResult loginOrRegister(String rawEmail, String rawPassword) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        String password = rawPassword == null ? "" : rawPassword;
        if (!EMAIL.matcher(email).matches() || email.length() > 254) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "邮箱格式不正确");
        }
        if (password.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入密码");
        }

        UserEntity user = users.findByEmail(email).orElse(null);
        boolean created = false;
        if (user == null) {
            user = new UserEntity();
            user.setEmail(email);
            user.setUsername(availableUsername(email.substring(0, email.indexOf('@'))));
            user.setDisplayName(email.substring(0, email.indexOf('@')));
            user.setPasswordHash(passwords.encode(password));
            user = users.save(user);
            created = true;
        } else if (!passwords.matches(password, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "邮箱或密码不正确");
        }

        TokenService.IssuedToken issued = tokens.issue(user);
        return new LoginResult(issued.token(), issued.expiresIn(), UserView.from(user), created);
    }

    public UserView currentUser(long userId) {
        UserEntity user = users.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户不存在"));
        return UserView.from(user);
    }

    private String availableUsername(String localPart) {
        String base = localPart.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (base.isBlank()) {
            base = "user";
        }
        if (base.length() > 32) {
            base = base.substring(0, 32);
        }
        String candidate = base;
        while (users.existsByUsername(candidate)) {
            String suffix = "_" + UUID.randomUUID().toString().substring(0, 4);
            candidate = (base.length() + suffix.length() > 32 ? base.substring(0, 32 - suffix.length()) : base) + suffix;
        }
        return candidate;
    }

    public record LoginResult(String token, long expiresIn, UserView user, boolean created) {
    }

    public record UserView(Long id, String email, String username, String displayName) {
        static UserView from(UserEntity user) {
            return new UserView(user.getId(), user.getEmail(), user.getUsername(), user.getDisplayName());
        }
    }
}
