package com.example.mymangaapp.mymangaapp.security.filter;

import jakarta.servlet.ServletException;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.lang.NonNull;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetailsService;
import com.example.mymangaapp.mymangaapp.security.utils.JwtUtils;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;

// OncePerRequestFilter là 1 filer trong filter chain
// Cứ mỗi http request đến là nó chạy 1 phát
// Để phục vụ cho việc authenticate jwt token xem có hợp lệ không
@Component
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
// Dù là public endpoint vẫn đi qua filter này nhé
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    JwtUtils jwtUtils;
    CustomUserDetailsService customUserDetailsService;

    // Dùng để đẩy Exception ở Filter về cho GlobalExceptionHandler
    // (@RestControllerAdvice) xử lý
    HandlerExceptionResolver resolver;

    public JwtAuthenticationFilter(
            JwtUtils jwtUtils,
            CustomUserDetailsService customUserDetailsService,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.jwtUtils = jwtUtils;
        this.customUserDetailsService = customUserDetailsService;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        // Cho phép /auth/logout đi thẳng vào AuthController để luôn xoá được cookie kể cả khi user vừa bị xoá/ban
        return "POST".equalsIgnoreCase(request.getMethod())
                && "/auth/logout".equals(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        try {
            String token = jwtUtils.parseToken(request);
            if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                var claims = jwtUtils.verifiedClaims(token);
                if (claims != null) {
                    var principal = customUserDetailsService.loadUserById(claims.getSubject());
                    var authentication = new UsernamePasswordAuthenticationToken(
                            principal, null, principal.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            }
        } catch (Exception e) {
            resolver.resolveException(request, response, null, e);
            return;
        }
        filterChain.doFilter(request, response);

    }

}
