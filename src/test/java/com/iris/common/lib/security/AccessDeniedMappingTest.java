package com.iris.common.lib.security;

import com.iris.common.lib.autoconfigure.AccessControlAutoConfiguration;
import com.iris.common.lib.utils.GlobalConstants;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccessDeniedMappingTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withPropertyValues("iris.access.role-mode=enforce")
            .withConfiguration(AutoConfigurations.of(AopAutoConfiguration.class, AccessControlAutoConfiguration.class))
            .withUserConfiguration(Mvc.class)
            .withBean(Things.class)
            .withBean(OwnershipResolver.class, NothingOwned::new);

    @Test
    void denialsKeepTheirStatusWithoutTheLibraryExceptionHandler() {
        runner.run(context -> assertStatuses(mockMvc(context)));
    }

    @Test
    void denialsKeepTheirStatusBesideAServiceCatchAll() {
        runner.withBean(CatchAll.class).run(context -> assertStatuses(mockMvc(context)));
    }

    private static MockMvc mockMvc(org.springframework.web.context.WebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context)
                .addFilters((request, response, chain) -> {
                    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(
                            (jakarta.servlet.http.HttpServletRequest) request));
                    try {
                        chain.doFilter(request, response);
                    } finally {
                        RequestContextHolder.resetRequestAttributes();
                    }
                })
                .build();
    }

    private static void assertStatuses(MockMvc mockMvc) throws Exception {
        mockMvc.perform(get("/admin"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.header.responseCode").value(401000));
        mockMvc.perform(get("/admin")
                        .header(GlobalConstants.HTTP_HEADER_USER_ID, UUID.randomUUID())
                        .header(GlobalConstants.HTTP_HEADER_USER_TYPE, "CUSTOMER"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/things/" + UUID.randomUUID())
                        .header(GlobalConstants.HTTP_HEADER_USER_ID, UUID.randomUUID())
                        .header(GlobalConstants.HTTP_HEADER_USER_TYPE, "CUSTOMER"))
                .andExpect(status().isNotFound());
    }

    @EnableWebMvc
    static class Mvc {
    }

    @RestController
    static class Things {
        @AllowAdmin
        @GetMapping("/admin")
        public String admin() {
            return "ok";
        }

        @RequiresOwnership(resource = "thing", id = "#id")
        @GetMapping("/things/{id}")
        public String thing(@PathVariable("id") UUID id) {
            return "ok";
        }
    }

    @ControllerAdvice
    static class CatchAll {
        @ExceptionHandler(Exception.class)
        public ResponseEntity<String> handle(Exception ex) {
            return ResponseEntity.internalServerError().build();
        }
    }

    static class NothingOwned implements OwnershipResolver {
        @Override
        public String resource() {
            return "thing";
        }

        @Override
        public boolean isOwner(UUID id, Caller caller) {
            return false;
        }
    }
}
