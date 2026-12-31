package com.iris.common.lib.security;

import com.iris.common.lib.utils.GlobalConstants;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The identity the gateway forwards in the request headers. */
public record Caller(UUID userId, String userType, Set<String> roles) {

    public static Optional<Caller> from(HttpServletRequest request) {
        String userId = request.getHeader(GlobalConstants.HTTP_HEADER_USER_ID);
        String userType = request.getHeader(GlobalConstants.HTTP_HEADER_USER_TYPE);
        if (userId == null || userType == null || userType.isBlank()) {
            return Optional.empty();
        }

        String type = userType.trim().toUpperCase(Locale.ROOT);
        String header = request.getHeader(GlobalConstants.HTTP_HEADER_USER_ROLES);
        Set<String> roles = header == null || header.isBlank()
                ? Set.of(type)
                : Arrays.stream(header.split(","))
                        .map(role -> role.trim().toUpperCase(Locale.ROOT))
                        .filter(role -> !role.isEmpty())
                        .collect(Collectors.toUnmodifiableSet());
        try {
            return Optional.of(new Caller(UUID.fromString(userId.trim()), type, roles));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
