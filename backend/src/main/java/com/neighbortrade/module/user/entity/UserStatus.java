package com.neighbortrade.module.user.entity;

/**
 * Mirrors the users.status CHECK constraint in V1.
 */
public enum UserStatus {
    ACTIVE,
    SUSPENDED,
    BANNED,
    DEACTIVATED
}