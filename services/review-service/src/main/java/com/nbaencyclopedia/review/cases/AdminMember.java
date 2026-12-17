package com.nbaencyclopedia.review.cases;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Review's own copy of who is an admin, built from identity's RoleGranted / RoleRevoked.
 * A token says ADMIN for up to 15 minutes after a revoke; this table knows sooner.
 */
@Entity
@Table(name = "admin_member")
public class AdminMember {

    @Id
    @Column(name = "admin_id")
    private UUID adminId;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private Instant since;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AdminMember() {
        // for JPA
    }

    public static AdminMember appointed(UUID adminId, Instant now) {
        AdminMember member = new AdminMember();
        member.adminId = adminId;
        member.active = true;
        member.since = now;
        member.updatedAt = now;
        return member;
    }

    public void setActive(boolean active, Instant now) {
        if (active && !this.active) {
            this.since = now;
        }
        this.active = active;
        this.updatedAt = now;
    }

    public UUID getAdminId() { return adminId; }
    public boolean isActive() { return active; }
}
