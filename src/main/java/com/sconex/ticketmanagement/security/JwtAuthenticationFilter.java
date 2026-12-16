package com.sconex.ticketmanagement.security;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.filter.OncePerRequestFilter;

import com.sconex.ticketmanagement.auth.RefreshTokenRepository;
import com.sconex.ticketmanagement.user.User;
import com.sconex.ticketmanagement.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

/** Not a @Component on purpose, so it is registered only inside the security chain. */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwt;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            try {
                UserPrincipal principal = jwt.parse(header.substring(7));
                // Deactivation and logout take effect immediately, not only when the token expires.
                if (users.findById(principal.id()).map(User::isActive).orElse(false)
                        && refreshTokens.existsByFamilyIdAndRevokedDateIsNull(principal.sessionId())) {
                    SecurityContextHolder.getContext()
                            .setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
                }
            } catch (JwtException | IllegalArgumentException e) {
                logger.debug("Rejected access token: " + e.getMessage());
            }
        }
        chain.doFilter(request, response);
    }
}
