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

    /** 演示账号种子（首次启动且无用户时创建；密码仅用于本地演示）。 */
    @Bean
    public org.springframework.boot.ApplicationRunner dataSeeder(CoreRepo core,
                                                                 org.springframework.security.crypto.password.PasswordEncoder encoder) {
        return args -> {
            if (core.countUsers() == 0) {
                core.insertUser("admin", encoder.encode("admin123"), "系统管理员", "ADMIN", "数字转型办公室");
                core.insertUser("wangmgr", encoder.encode("wang123"), "王建国", "CUSTOMER_MANAGER", "客户经理一部");
                core.insertUser("lisol", encoder.encode("li123"), "李文静", "SOLUTION_MANAGER", "解决方案部");
                core.insertUser("zhangpm", encoder.encode("zhang123"), "张立", "PROJECT_MANAGER", "项目管理部");
            }
        };
    }
}
