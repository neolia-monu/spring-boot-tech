package io.nexuspay.status.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

public class InternalApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String API_KEY_HEADER = "X-Internal-Monitor-Key";

    private final byte[] expectedKeyBytes;

    public InternalApiKeyAuthFilter(String expectedApiKey) {
        this.expectedKeyBytes = (expectedApiKey != null && !expectedApiKey.isBlank())
                ? expectedApiKey.trim().getBytes(StandardCharsets.UTF_8)
                : new byte[0];
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (expectedKeyBytes.length > 0 && SecurityContextHolder.getContext().getAuthentication() == null) {
            String supplied = request.getHeader(API_KEY_HEADER);
            if (supplied != null && !supplied.isBlank()) {
                byte[] suppliedBytes = supplied.trim().getBytes(StandardCharsets.UTF_8);
                if (MessageDigest.isEqual(expectedKeyBytes, suppliedBytes)) {
                    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                            "internal-monitor-key",
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_INTERNAL_OPS"))
                    );
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
