package com.iris.common.lib.security;

import java.util.UUID;

public interface OwnershipResolver {

    String resource();

    boolean isOwner(UUID id, Caller caller);
}
