package com.dss.api.config;

import com.dss.api.model.Role;
import com.dss.api.model.User;
import com.dss.api.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean seedEnabled;
    private final String adminUsername;
    private final String adminEmail;
    private final String adminPassword;

    public DataInitializer(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           @Value("${admin.seed.enabled:true}") boolean seedEnabled,
                           @Value("${admin.seed.username:admin}") String adminUsername,
                           @Value("${admin.seed.email:admin@dss.local}") String adminEmail,
                           @Value("${admin.seed.password:Admin@123}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.seedEnabled = seedEnabled;
        this.adminUsername = adminUsername;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(String... args) {
        backfillExistingUsers();
        seedAdminUser();
    }

    private void backfillExistingUsers() {
        userRepository.findAll().forEach(user -> {
            boolean changed = false;
            if (user.getRole() == null) {
                user.setRole(Role.USER);
                changed = true;
            }
            if (user.getLocked() == null) {
                user.setLocked(false);
                changed = true;
            }
            if (changed) {
                userRepository.save(user);
            }
        });
    }

    private void seedAdminUser() {
        if (!seedEnabled) {
            return;
        }
        if (userRepository.existsByUsername(adminUsername)) {
            userRepository.findByUsername(adminUsername).ifPresent(existing -> {
                if (existing.getRole() != Role.ADMIN) {
                    existing.setRole(Role.ADMIN);
                    existing.setLocked(false);
                    userRepository.save(existing);
                    log.info("Promoted existing user '{}' to ADMIN role", adminUsername);
                }
            });
            return;
        }

        User admin = new User();
        admin.setUsername(adminUsername);
        admin.setEmail(adminEmail);
        admin.setPasswordHash(passwordEncoder.encode(adminPassword));
        admin.setRole(Role.ADMIN);
        admin.setLocked(false);
        admin.setCreatedAt(Instant.now());
        userRepository.save(admin);
        log.info("Created default admin user '{}' (change password after first login)", adminUsername);
    }
}
