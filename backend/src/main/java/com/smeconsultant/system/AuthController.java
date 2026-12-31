package com.smeconsultant.system;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authManager;
    private final SecurityContextRepository contextRepository;
    private final CoreRepo core;
    private final AiRepo aiRepo;

    public AuthController(AuthenticationManager authManager,
                          SecurityContextRepository contextRepository,
                          CoreRepo core, AiRepo aiRepo) {
        this.authManager = authManager;
        this.contextRepository = contextRepository;
        this.core = core;
        this.aiRepo = aiRepo;
    }

    public record LoginBody(String username, String password) {}

    @PostMapping("/login")
    public Map<String, Object> login(@org.springframework.web.bind.annotation.RequestBody LoginBody body,
                                     HttpServletRequest request,
                                     HttpServletResponse response) {
        try {
            Authentication auth = authManager.authenticate(
                    new UsernamePasswordAuthenticationToken(body.username(), body.password()));
            SecurityContext ctx = SecurityContextHolder.createEmptyContext();
            ctx.setAuthentication(auth);
            SecurityContextHolder.setContext(ctx);
            contextRepository.saveContext(ctx, request, response);
            var user = core.findUser(body.username()).orElseThrow();
            aiRepo.log(user.id(), "LOGIN", "sys_user", String.valueOf(user.id()), null);
            return Map.of("username", user.username(), "displayName", user.displayName(),
                    "role", user.role(), "orgName", user.orgName());
        } catch (AuthenticationException e) {
            org.slf4j.LoggerFactory.getLogger(AuthController.class)
                    .warn("login failed for {}: {}", body.username(), e.getClass().getSimpleName());
            throw new BizException(ErrorCodes.AUTH_LOGIN_FAILED, "用户名或密码错误");
        }
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return Map.of("ok", true);
    }

    @GetMapping("/me")
    public Map<String, Object> me(Authentication auth) {
        var user = core.findUser(auth.getName()).orElseThrow();
        return Map.of("username", user.username(), "displayName", user.displayName(),
                "role", user.role(), "orgName", user.orgName());
    }
}
