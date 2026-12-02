package com.spa.spabookingservice.support;

import com.spa.spabookingservice.entity.BranchEntity;
import com.spa.spabookingservice.entity.RoleEntity;
import com.spa.spabookingservice.entity.ServiceEntity;
import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.repository.BranchRepository;
import com.spa.spabookingservice.repository.RoleRepository;
import com.spa.spabookingservice.repository.ServiceRepository;
import com.spa.spabookingservice.repository.UserRepository;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;

/**
 * Nền cho test tích hợp: Postgres 16 + Redis 7 thật chạy trong Docker (Testcontainers).
 * Mỗi test tự tạo dữ liệu với giá trị ngẫu nhiên nên không phụ thuộc dữ liệu có sẵn trong DB.
 * Chạy bằng: ./gradlew integrationTest  (cần Docker đang chạy)
 */
@SpringBootTest
@Tag("integration")
public abstract class AbstractIntegrationTest {

    static final GenericContainer<?> POSTGRES = new GenericContainer<>("postgres:16-alpine")
            .withEnv("POSTGRES_DB", "spa_test")
            .withEnv("POSTGRES_USER", "test")
            .withEnv("POSTGRES_PASSWORD", "test")
            .withExposedPorts(5432)
            // Postgres khởi động 2 lần (init rồi restart) nên log "ready" xuất hiện 2 lần
            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379)
            .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*\\n", 1));

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/spa_test");
        registry.add("spring.datasource.username", () -> "test");
        registry.add("spring.datasource.password", () -> "test");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));

        // Cấp JWT secret giả lập cho môi trường CI
        registry.add("app.jwt.secret", () -> "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970");
        registry.add("jwt.secret", () -> "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970");
    }

    // Mock JavaMailSenderImpl để MailHealthContributorAutoConfiguration vẫn tìm thấy bean hợp lệ
    @MockitoBean
    protected JavaMailSenderImpl mailSender;

    @Autowired protected BranchRepository branchRepository;
    @Autowired protected ServiceRepository serviceRepository;
    @Autowired protected UserRepository userRepository;
    @Autowired protected RoleRepository roleRepository;

    protected BranchEntity createBranch() {
        return branchRepository.save(BranchEntity.builder()
                .name("Chi nhánh " + UUID.randomUUID())
                .address("1 Test Street")
                .phone("0901234567")
                .openTime(LocalTime.of(8, 0))
                .closeTime(LocalTime.of(21, 0))
                .active(true)
                .build());
    }

    protected ServiceEntity createService(int minutes) {
        return serviceRepository.save(ServiceEntity.builder()
                .name("Dịch vụ " + UUID.randomUUID())
                .price(new BigDecimal("300000"))
                .durationMinutes(minutes)
                .build());
    }

    protected UserEntity createStaff(BranchEntity branch) {
        RoleEntity role = roleRepository.findByName("ROLE_STAFF").orElseThrow();
        String id = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(UserEntity.builder()
                .fullName("KTV " + id)
                .email("staff-" + id + "@spa.test")
                .phone("09" + (int) (Math.random() * 90000000 + 10000000))
                .password("x")
                .branch(branch)
                .roles(Set.of(role))
                .build());
    }

    protected UserEntity createCustomer() {
        RoleEntity role = roleRepository.findByName("ROLE_CUSTOMER").orElseThrow();
        String id = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(UserEntity.builder()
                .fullName("Khách " + id)
                .email("customer-" + id + "@spa.test")
                .phone("09" + (int) (Math.random() * 90000000 + 10000000))
                .password("x")
                .roles(Set.of(role))
                .build());
    }
}