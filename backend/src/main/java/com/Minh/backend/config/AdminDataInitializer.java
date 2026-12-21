package com.Minh.backend.config;

import com.Minh.backend.entity.User;
import com.Minh.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seed tài khoản demo admin (ROLE_ADMIN) và khách hàng (ROLE_USER) khi khởi động nếu chưa tồn tại.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AdminDataInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        seedUserIfMissing("admin", "Admin@123", "System Administrator", "ROLE_ADMIN");
        seedUserIfMissing("user", "User@123", "EasyBooks Demo Customer", "ROLE_USER");
    }

    private void seedUserIfMissing(String username, String rawPassword, String fullName, String role) {
        if (userRepository.existsByUsername(username)) {
            return;
        }

        User account = new User();
        account.setUsername(username);
        account.setPasswordHash(passwordEncoder.encode(rawPassword));
        account.setFullName(fullName);
        account.setRole(role);
        account.setEnabled(true);
        userRepository.save(account);

        log.info("Seeded default account (username={}, role={})", username, role);
    }
}
