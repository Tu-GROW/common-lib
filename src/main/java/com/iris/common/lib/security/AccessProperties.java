package com.iris.common.lib.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "iris.access")
public class AccessProperties {

    /** Applies to role checks only. Ownership checks are always enforced. */
    private RoleMode roleMode = RoleMode.LOG_ONLY;

    public enum RoleMode {
        LOG_ONLY, ENFORCE
    }
}
