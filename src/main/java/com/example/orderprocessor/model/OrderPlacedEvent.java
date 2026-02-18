package com.example.orderprocessor.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record OrderPlacedEvent(
        @NotBlank String orderId,
        @NotBlank String productId,
        @NotNull @Min(1) Integer quantity,
        @NotBlank String customerId,
        @NotNull Instant timestamp
) {
}
