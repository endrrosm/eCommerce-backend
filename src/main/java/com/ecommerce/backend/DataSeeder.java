package com.ecommerce.backend;

import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public DataSeeder(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public void run(String... args) throws Exception {
        if (userRepository.findByEmail("ender@test.com").isEmpty()) {
            
            User testUser = new User();
            testUser.setFirstName("Ender");
            testUser.setLastName("Test");
            testUser.setEmail("ender@test.com");
            testUser.setRoleType("INDIVIDUAL");
            testUser.setPasswordHash(passwordEncoder.encode("123456")); 

            userRepository.save(testUser);
            System.out.println("✅ HARİKA HABER: Test kullanıcısı oluşturuldu ve şifresi GERÇEK bir BCrypt ile veritabanına kaydedildi!");
        }
    }
}