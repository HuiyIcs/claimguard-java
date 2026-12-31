package com.claimguard;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@MapperScan("com.claimguard.persistence.mapper")
public class ClaimGuardApplication {

    public static void main(String[] args) {
        SpringApplication.run(ClaimGuardApplication.class, args);
    }
}
