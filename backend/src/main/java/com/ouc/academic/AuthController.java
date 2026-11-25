package com.ouc.academic;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final AuthService auth;
    private final CsrfTokenRepository tokens;
    AuthController(AuthService auth, CsrfTokenRepository tokens) {
        this.auth = auth;
        this.tokens = tokens;
    }

    static AuthService.Session session(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null && session.getAttribute(AuthService.SESSION) instanceof AuthService.Session value) return value;
        throw ApiError.auth();
    }

    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @PostMapping("/login")
    AuthService.Identity login(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        var input = new Input(body);
        var existing = request.getSession(false);
        if (existing != null) existing.invalidate();
        return renew(auth.login(input.text("username", "账号", 64), input.password("password")), request, response);
    }

    @GetMapping("/me")
    AuthService.Identity me(HttpServletRequest request) { return auth.identity(session(request)); }

    @PostMapping("/mfa/verify")
    AuthService.Identity mfa(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        var identity = session(request);
        if (!AuthService.VERIFY.equals(identity.state())) throw ApiError.denied();
        return renew(auth.verify(identity, new Input(body).text("code", "验证码", 6), null), request, response);
    }

    @PostMapping("/totp/enroll")
    AuthService.Enrollment enroll(HttpServletRequest request) {
        var identity = session(request);
        if (!AuthService.ENROLL.equals(identity.state())) throw ApiError.denied();
        var session = request.getSession(false);
        synchronized (session) {
            byte[] secret = (byte[]) session.getAttribute(AuthService.ENROLLMENT);
            if (secret == null) {
                secret = auth.newSecret();
                session.setAttribute(AuthService.ENROLLMENT, secret);
            }
            return auth.enrollment(identity, secret);
        }
    }

    @PostMapping("/totp/verify-enrollment")
    AuthService.Identity verifyEnrollment(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        var identity = session(request);
        if (!AuthService.ENROLL.equals(identity.state())) throw ApiError.denied();
        byte[] secret = (byte[]) request.getSession(false).getAttribute(AuthService.ENROLLMENT);
        return renew(auth.verify(identity, new Input(body).text("code", "验证码", 6), secret), request, response);
    }

    @PostMapping("/password/change")
    ResponseEntity<Void> change(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        var input = new Input(body);
        renew(auth.changePassword(session(request), input.password("currentPassword"), input.password("newPassword")), request, response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/role")
    AuthService.Identity role(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        return renew(auth.switchRole(session(request), new Input(body).text("role", "角色", 7)), request, response);
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        tokens.saveToken(null, request, response);
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        var cookie = new jakarta.servlet.http.Cookie("OUC_SESSION", "");
        cookie.setHttpOnly(true);
        cookie.setSecure(request.isSecure());
        cookie.setMaxAge(0);
        cookie.setPath("/");
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
        return ResponseEntity.noContent().build();
    }

    private AuthService.Identity renew(AuthService.Session next, HttpServletRequest request, HttpServletResponse response) {
        var session = request.getSession(true);
        request.changeSessionId();
        session.removeAttribute(AuthService.ENROLLMENT);
        session.setAttribute(AuthService.SESSION, next);
        session.setMaxInactiveInterval(AuthService.READY.equals(next.state()) ? 1800 : 300);
        tokens.saveToken(null, request, response);
        return auth.identity(next);
    }
}
