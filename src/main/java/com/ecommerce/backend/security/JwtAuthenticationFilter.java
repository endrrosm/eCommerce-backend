package com.ecommerce.backend.security;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        SecurityContextHolder.clearContext();
        String authorizationHeader = request.getHeader(HttpHeaders.AUTHORIZATION);

        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            String token = authorizationHeader.substring(7);

            try {
                AuthenticatedUser authenticatedUser = jwtService.parseToken(token);
                if (authenticatedUser.roleType() == null || authenticatedUser.roleType().isBlank()) {
                    throw new IllegalArgumentException("JWT role is missing");
                }
                var authorities = List.of(
                    new SimpleGrantedAuthority("ROLE_" + authenticatedUser.roleType().toUpperCase())
                );
                var authentication = new UsernamePasswordAuthenticationToken(
                    authenticatedUser,
                    null,
                    authorities
                );
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } catch (IllegalArgumentException ex) {
                SecurityContextHolder.clearContext();
                request.setAttribute("jwt.error", ex.getMessage());
            }
        }

        filterChain.doFilter(request, response);
    }
}
