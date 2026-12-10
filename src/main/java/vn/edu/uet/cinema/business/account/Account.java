package vn.edu.uet.cinema.business.account;

import java.util.UUID;
import java.time.Instant;

public record Account(UUID id, String email, String passwordHash, String fullName, Role role, Instant emailVerifiedAt) {
    public Account(UUID id, String email, String passwordHash, String fullName, Role role) {
        this(id,email,passwordHash,fullName,role,null);
    }
}
