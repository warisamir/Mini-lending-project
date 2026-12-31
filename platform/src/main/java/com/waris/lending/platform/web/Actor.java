package com.waris.lending.platform.web;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.springframework.security.oauth2.jwt.Jwt;

/** The authenticated person behind a request. Built only from a verified token, never from request data. */
public record Actor(String id, Set<Role> roles) {

    public Actor {
        roles = Set.copyOf(roles);
    }

    /** Reads roles from {@code realm_access.roles}, where Keycloak puts them. Unknown roles grant nothing. */
    public static Actor from(Jwt token) {
        String id = token.getSubject();
        if (id == null || id.isBlank()) {
            throw DomainException.forbidden("The access token has no subject");
        }
        Set<Role> roles = EnumSet.noneOf(Role.class);
        if (token.getClaims().get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof Collection<?> names) {
            for (Role role : Role.values()) {
                if (names.contains(role.name())) {
                    roles.add(role);
                }
            }
        }
        return new Actor(id, roles);
    }

    public boolean isStaff() {
        return roles.contains(Role.ANALYST) || roles.contains(Role.APPROVER);
    }

    public void require(Role role) {
        if (!roles.contains(role)) {
            throw DomainException.forbidden("This action needs the role " + role);
        }
    }

}
