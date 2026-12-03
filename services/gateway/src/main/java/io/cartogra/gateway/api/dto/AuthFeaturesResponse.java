package io.cartogra.gateway.api.dto;

public record AuthFeaturesResponse(boolean signupEnabled, boolean guestEnabled, boolean waitlistEnabled) {}
