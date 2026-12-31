package com.iris.common.lib.security;

import com.iris.common.lib.autoconfigure.AccessControlAutoConfiguration;
import com.iris.common.lib.exception.ApiException;
import com.iris.common.lib.utils.GlobalConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessControlAdvisorTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID OWNED = UUID.randomUUID();

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AopAutoConfiguration.class, AccessControlAutoConfiguration.class))
            .withBean(Endpoints.class)
            .withBean(MerchantEndpoints.class)
            .withBean(OwnershipResolver.class, ThingResolver::new);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void shortcutAllowsOnlyItsRole() {
        enforced(endpoints -> {
            callAs("MERCHANT");
            assertThat(endpoints.merchantOnly()).isEqualTo("ok");

            callAs("CUSTOMER");
            assertDenied(endpoints::merchantOnly, 403);
            assertDenied(endpoints::adminOnly, 403);
        });
    }

    @Test
    void stackedShortcutsAndRoleListsAllowAnyOf() {
        enforced(endpoints -> {
            callAs("CUSTOMER");
            assertThat(endpoints.either()).isEqualTo("ok");
            assertThat(endpoints.listed()).isEqualTo("ok");

            callAs("MERCHANT");
            assertThat(endpoints.either()).isEqualTo("ok");
            assertThat(endpoints.listed()).isEqualTo("ok");
        });
    }

    @Test
    void rolesHeaderWinsOverUserType() {
        enforced(endpoints -> {
            callAs("CUSTOMER").addHeader(GlobalConstants.HTTP_HEADER_USER_ROLES, "CUSTOMER, ADMIN");

            assertThat(endpoints.adminOnly()).isEqualTo("ok");
        });
    }

    @Test
    void methodRoleReplacesClassRole() {
        runner.withPropertyValues("iris.access.role-mode=enforce").run(context -> {
            MerchantEndpoints endpoints = context.getBean(MerchantEndpoints.class);

            callAs("CUSTOMER");
            assertDenied(endpoints::inherited, 403);
            assertThat(endpoints.overridden()).isEqualTo("ok");

            callAs("MERCHANT");
            assertThat(endpoints.inherited()).isEqualTo("ok");
            assertDenied(endpoints::overridden, 403);
        });
    }

    @Test
    void classRoleCoversInheritedHandlers() {
        runner.withPropertyValues("iris.access.role-mode=enforce")
                .withBean(InheritingEndpoints.class)
                .run(context -> {
                    InheritingEndpoints endpoints = context.getBean(InheritingEndpoints.class);

                    callAs("CUSTOMER");
                    assertDenied(endpoints::fromBase, 403);

                    callAs("MERCHANT");
                    assertThat(endpoints.fromBase()).isEqualTo("ok");
                });
    }

    @Test
    void nearestRoleAnnotationReplacesInheritedOnes() {
        runner.withPropertyValues("iris.access.role-mode=enforce")
                .withBean(AdminOnlyChild.class)
                .withBean(OverridingEndpoints.class)
                .run(context -> {
                    AdminOnlyChild child = context.getBean(AdminOnlyChild.class);
                    OverridingEndpoints overriding = context.getBean(OverridingEndpoints.class);

                    callAs("MERCHANT");
                    assertDenied(child::fromBase, 403);
                    assertDenied(overriding::merchantOnly, 403);

                    callAs("ADMIN");
                    assertThat(child.fromBase()).isEqualTo("ok");
                    assertThat(overriding.merchantOnly()).isEqualTo("ok");
                });
    }

    @Test
    void emptyRoleListDeniesEveryone() {
        runner.withPropertyValues("iris.access.role-mode=enforce").run(context -> {
            Endpoints endpoints = context.getBean(Endpoints.class);
            MerchantEndpoints merchantEndpoints = context.getBean(MerchantEndpoints.class);

            assertDenied(endpoints::nobody, 401);

            callAs("MERCHANT");
            assertDenied(endpoints::nobody, 403);
            assertDenied(merchantEndpoints::closed, 403);
        });
    }

    @Test
    void missingOrMalformedIdentityIsUnauthorized() {
        enforced(endpoints -> {
            assertDenied(endpoints::merchantOnly, 401);

            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader(GlobalConstants.HTTP_HEADER_USER_ID, "not-a-uuid");
            request.addHeader(GlobalConstants.HTTP_HEADER_USER_TYPE, "MERCHANT");
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            assertDenied(endpoints::merchantOnly, 401);
        });
    }

    @Test
    void logOnlyByDefaultAllowsWrongRoleButNotWrongOwner() {
        runner.run(context -> {
            Endpoints endpoints = context.getBean(Endpoints.class);
            callAs("CUSTOMER");

            assertThat(endpoints.merchantOnly()).isEqualTo("ok");
            assertDenied(() -> endpoints.get(UUID.randomUUID()), 404);
        });
    }

    @Test
    void ownershipUsesTheResolver() {
        enforced(endpoints -> {
            callAs("CUSTOMER");

            assertThat(endpoints.get(OWNED)).isEqualTo("ok");
            assertThat(endpoints.create(new CreateRequest(OWNED))).isEqualTo("ok");
            assertThat(endpoints.getByText(OWNED.toString())).isEqualTo("ok");
            assertDenied(() -> endpoints.get(UUID.randomUUID()), 404);
            assertDenied(() -> endpoints.create(new CreateRequest(null)), 404);
            assertDenied(() -> endpoints.getByText("not-a-uuid"), 404);
        });
    }

    @Test
    void ownershipDeclaredHigherInTheHierarchyIsEnforced() {
        runner.withBean(OwnedImpl.class).run(context -> {
            OwnedImpl endpoints = context.getBean(OwnedImpl.class);
            callAs("CUSTOMER");

            assertDenied(() -> endpoints.viaInterface(UUID.randomUUID()), 404);
            assertDenied(() -> endpoints.viaSuperclass(UUID.randomUUID()), 404);
        });
    }

    @Test
    void ownershipRequiresMatchingUserType() {
        enforced(endpoints -> {
            callAs("CUSTOMER");

            assertThat(endpoints.getForType("customer", OWNED)).isEqualTo("ok");
            assertDenied(() -> endpoints.getForType("MERCHANT", OWNED), 403);
        });
    }

    @Test
    void unknownResourceFailsClosed() {
        enforced(endpoints -> {
            callAs("CUSTOMER");

            assertThatThrownBy(() -> endpoints.unresolved(OWNED)).isInstanceOf(IllegalStateException.class);
        });
    }

    private void enforced(Consumer<Endpoints> test) {
        runner.withPropertyValues("iris.access.role-mode=enforce")
                .run(context -> test.accept(context.getBean(Endpoints.class)));
    }

    private static MockHttpServletRequest callAs(String userType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(GlobalConstants.HTTP_HEADER_USER_ID, USER.toString());
        request.addHeader(GlobalConstants.HTTP_HEADER_USER_TYPE, userType);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    private static void assertDenied(Runnable call, int status) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getHttpStatusCode()).isEqualTo(status));
    }

    record CreateRequest(UUID thingId) {
    }

    static class ThingResolver implements OwnershipResolver {
        @Override
        public String resource() {
            return "thing";
        }

        @Override
        public boolean isOwner(UUID id, Caller caller) {
            return OWNED.equals(id) && USER.equals(caller.userId());
        }
    }

    interface OwnedApi {
        @RequiresOwnership(resource = "thing", id = "#id")
        String viaInterface(UUID id);
    }

    static class OwnedBase {
        @RequiresOwnership(resource = "thing", id = "#id")
        public String viaSuperclass(UUID id) {
            return "ok";
        }
    }

    static class OwnedImpl extends OwnedBase implements OwnedApi {
        @Override
        public String viaInterface(UUID id) {
            return "ok";
        }

        @Override
        public String viaSuperclass(UUID id) {
            return "ok";
        }
    }

    static class Endpoints {
        @AllowMerchant
        public String merchantOnly() {
            return "ok";
        }

        @AllowAdmin
        public String adminOnly() {
            return "ok";
        }

        @AllowCustomer
        @AllowMerchant
        public String either() {
            return "ok";
        }

        @RequiresRole({Roles.CUSTOMER, Roles.MERCHANT})
        public String listed() {
            return "ok";
        }

        @RequiresRole({})
        public String nobody() {
            return "ok";
        }

        @RequiresOwnership(resource = "thing", id = "#id")
        public String get(UUID id) {
            return "ok";
        }

        @RequiresOwnership(resource = "thing", id = "#id")
        public String getByText(String id) {
            return "ok";
        }

        @RequiresOwnership(resource = "thing", id = "#request.thingId()")
        public String create(CreateRequest request) {
            return "ok";
        }

        @RequiresOwnership(resource = "thing", id = "#id", userType = "#userType")
        public String getForType(String userType, UUID id) {
            return "ok";
        }

        @RequiresOwnership(resource = "missing", id = "#id")
        public String unresolved(UUID id) {
            return "ok";
        }
    }

    @AllowMerchant
    static class MerchantEndpoints {
        public String inherited() {
            return "ok";
        }

        @AllowCustomer
        public String overridden() {
            return "ok";
        }

        @RequiresRole({})
        public String closed() {
            return "ok";
        }
    }

    static class BaseEndpoints {
        public String fromBase() {
            return "ok";
        }
    }

    @AllowMerchant
    static class InheritingEndpoints extends BaseEndpoints {
    }

    @AllowAdmin
    static class AdminOnlyChild extends InheritingEndpoints {
    }

    static class OverridingEndpoints extends Endpoints {
        @Override
        @AllowAdmin
        public String merchantOnly() {
            return "ok";
        }
    }
}
