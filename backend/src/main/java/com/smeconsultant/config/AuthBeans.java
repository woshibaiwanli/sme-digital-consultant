package com.smeconsultant.config;

import com.smeconsultant.repo.CoreRepo;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.List;

@Configuration
public class AuthBeans {

    @Bean
    public UserDetailsService userDetailsService(CoreRepo core) {
        return username -> core.findUser(username)
                .map(u -> User.withUsername(u.username())
                        .password(u.passwordHash())
                        .roles(u.role())
                        .disabled(!Boolean.TRUE.equals(u.enabled()))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("用户不存在: " + username));
    }

}
