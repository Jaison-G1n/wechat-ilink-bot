package com.example.ilinkbot.db.enums;

/** States for one user-confirmed browser publishing attempt. */
public enum PublishSessionStatus {
    CREATED,
    FILLING,
    WAITING_USER_PUBLISH,
    CONFIRMED,
    FAILED,
    EXPIRED
}
