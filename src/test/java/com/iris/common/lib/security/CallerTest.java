package com.iris.common.lib.security;

import com.iris.common.lib.utils.GlobalConstants;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CallerTest {

    private final String userId = UUID.randomUUID().toString();

    @Test
    void needsBothUserIdAndUserType() {
        assertThat(Caller.from(request(null, "CUSTOMER", null))).isEmpty();
        assertThat(Caller.from(request(userId, null, null))).isEmpty();
        assertThat(Caller.from(request(userId, "  ", null))).isEmpty();
    }

    @Test
    void blankRolesHeaderFallsBackToUserType() {
        assertThat(Caller.from(request(userId, "customer", " ")).orElseThrow().roles())
                .containsExactly("CUSTOMER");
    }

    @Test
    void ignoresEmptyRoleEntries() {
        assertThat(Caller.from(request(userId, "MERCHANT", "merchant,, admin,")).orElseThrow().roles())
                .containsExactlyInAnyOrder("MERCHANT", "ADMIN");
    }

    private static MockHttpServletRequest request(String userId, String userType, String roles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (userId != null) {
            request.addHeader(GlobalConstants.HTTP_HEADER_USER_ID, userId);
        }
        if (userType != null) {
            request.addHeader(GlobalConstants.HTTP_HEADER_USER_TYPE, userType);
        }
        if (roles != null) {
            request.addHeader(GlobalConstants.HTTP_HEADER_USER_ROLES, roles);
        }
        return request;
    }
}
