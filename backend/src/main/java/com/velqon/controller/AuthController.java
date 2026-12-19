package com.velqon.controller;

import com.velqon.config.VelqonProperties;
import com.velqon.model.UserDocument;
import com.velqon.repository.UserRepository;
import com.velqon.security.JwtService;
import com.velqon.service.ContextStoreService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final VelqonProperties properties;
    private final ContextStoreService contextStoreService;

    public AuthController(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            VelqonProperties properties,
            ContextStoreService contextStoreService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.properties = properties;
        this.contextStoreService = contextStoreService;
    }

    @PostMapping("/register")
    public AuthResponse register(@RequestBody RegisterRequest request) {
        if (request.username() == null || request.username().isBlank() ||
            request.password() == null || request.password().length() < 6) {
            throw new IllegalArgumentException("Username and password (min 6 chars) are required.");
        }
        if (userRepository.findByUsername(request.username().trim()).isPresent()) {
            throw new IllegalArgumentException("Username already exists.");
        }

        UserDocument user = new UserDocument();
        user.setUsername(request.username().trim());
        user.setEmail(request.email() == null ? "" : request.email().trim());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setTokenLimit(properties.getSecurity().getDefaultTokenLimit());
        user.setDailyTokenLimit(properties.getSecurity().getDailyTokenLimit());
        UserDocument saved = userRepository.save(user);

        ContextStoreService.DailyTokenBudgetStatus budget = contextStoreService.getDailyTokenBudgetStatus(saved);
        String token = jwtService.generateToken(saved.getId(), saved.getUsername(), saved.getRole());
        return new AuthResponse(token, saved.getUsername(), saved.getTokensUsed(), saved.getTokenLimit(),
                budget.dailyTokensUsed(), budget.dailyTokensReserved(), budget.dailyTokenLimit(),
                budget.budgetDateIst(), budget.nextResetAt());
    }

    @PostMapping("/login")
    public AuthResponse login(@RequestBody LoginRequest request) {
        if (request == null || request.username() == null || request.username().isBlank()
                || request.password() == null || request.password().isBlank()) {
            throw new IllegalArgumentException("Invalid username or password.");
        }
        UserDocument user = userRepository.findByUsername(request.username().trim())
                .orElseThrow(() -> new IllegalArgumentException("Invalid username or password."));
        if (user.getPasswordHash() == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid username or password.");
        }
        ContextStoreService.DailyTokenBudgetStatus budget = contextStoreService.getDailyTokenBudgetStatus(user);
        String token = jwtService.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new AuthResponse(token, user.getUsername(), user.getTokensUsed(), user.getTokenLimit(),
                budget.dailyTokensUsed(), budget.dailyTokensReserved(), budget.dailyTokenLimit(),
                budget.budgetDateIst(), budget.nextResetAt());
    }

    @GetMapping("/me")
    public UserProfile me(Authentication auth) {
        if (auth == null) {
            throw new IllegalArgumentException("Not authenticated.");
        }
        UserDocument user = userRepository.findByUsername(auth.getName())
                .orElseThrow(() -> new IllegalArgumentException("User not found."));
        ContextStoreService.DailyTokenBudgetStatus budget = contextStoreService.getDailyTokenBudgetStatus(user);
        return new UserProfile(user.getId(), user.getUsername(), user.getEmail(), user.getTokensUsed(), user.getTokenLimit(),
                budget.dailyTokensUsed(), budget.dailyTokensReserved(), budget.dailyTokenLimit(),
                budget.budgetDateIst(), budget.nextResetAt());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    public record RegisterRequest(String username, String email, String password) {}
    public record LoginRequest(String username, String password) {}
    public record AuthResponse(
            String token,
            String username,
            long tokensUsed,
            long tokenLimit,
            long dailyTokensUsed,
            long dailyTokensReserved,
            long dailyTokenLimit,
            String tokenBudgetDateIst,
            String tokenBudgetNextResetAt
    ) {}
    public record UserProfile(
            String id,
            String username,
            String email,
            long tokensUsed,
            long tokenLimit,
            long dailyTokensUsed,
            long dailyTokensReserved,
            long dailyTokenLimit,
            String tokenBudgetDateIst,
            String tokenBudgetNextResetAt
    ) {}
}
