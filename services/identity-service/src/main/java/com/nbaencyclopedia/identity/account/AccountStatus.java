package com.nbaencyclopedia.identity.account;

public enum AccountStatus {
    PENDING_VERIFICATION,
    ACTIVE,
    SUSPENDED,
    PENDING_DELETION,
    DELETED;

    /** Who may sign in. Suspended users can still read; pending-deletion users must be able to defend themselves. */
    public boolean canSignIn() {
        return this == ACTIVE || this == SUSPENDED || this == PENDING_DELETION;
    }
}
